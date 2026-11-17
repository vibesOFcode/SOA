package ma.mobility.integration.bridge.rail;

import jakarta.annotation.PreDestroy;
import ma.mobility.integration.bridge.core.OperatorUnavailableException;
import mobility.rail.NotAvailable;
import mobility.rail.RailBooking;
import mobility.rail.RailBookingHelper;
import org.omg.CORBA.BAD_PARAM;
import org.omg.CORBA.COMM_FAILURE;
import org.omg.CORBA.CompletionStatus;
import org.omg.CORBA.INV_OBJREF;
import org.omg.CORBA.OBJECT_NOT_EXIST;
import org.omg.CORBA.ORB;
import org.omg.CORBA.SystemException;
import org.omg.CORBA.TIMEOUT;
import org.omg.CORBA.TRANSIENT;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Accès bas niveau à l'objet distant {@code mobility::rail::RailBooking}.
 *
 * <p>Responsabilités propres à CORBA, invisibles du reste de la plateforme :</p>
 * <ul>
 *   <li><b>Bootstrap</b> : lecture de l'IOR (fichier partagé), {@code string_to_object},
 *       puis {@code RailBookingHelper.narrow}.</li>
 *   <li><b>Reconnexion</b> : le serveur publie un NOUVEL IOR à chaque redémarrage.
 *       Sur {@code COMM_FAILURE}/{@code TRANSIENT}/{@code OBJECT_NOT_EXIST}, la
 *       référence est invalidée et l'IOR relu.</li>
 *   <li><b>Rejeu sûr</b> : une exception système CORBA porte un
 *       {@link CompletionStatus}. Un appel n'est rejoué que s'il est idempotent
 *       ({@code search}, {@code cancel}) OU si l'ORB garantit qu'il n'a pas été
 *       exécuté ({@code COMPLETED_NO}). Un {@code hold} en {@code COMPLETED_MAYBE}
 *       n'est jamais rejoué : on risquerait un double maintien.</li>
 *   <li><b>Délais</b> : timeouts de connexion et de réponse JacORB.</li>
 * </ul>
 */
@Component
public class RailBookingClient {

    private static final Logger log = LoggerFactory.getLogger(RailBookingClient.class);

    /** Appel CORBA pouvant lever l'exception utilisateur de l'IDL. */
    @FunctionalInterface
    public interface CorbaCall<T> {
        T apply(RailBooking railBooking) throws NotAvailable;
    }

    private final RailProperties properties;
    private final ORB orb;
    private volatile RailBooking reference;
    private volatile String currentIor;

    public RailBookingClient(RailProperties properties) {
        this.properties = properties;
        this.orb = ORB.init(new String[0], orbProperties(properties));
    }

    static Properties orbProperties(RailProperties p) {
        Properties props = new Properties();
        props.setProperty("org.omg.CORBA.ORBClass", "org.jacorb.orb.ORB");
        props.setProperty("org.omg.CORBA.ORBSingletonClass", "org.jacorb.orb.ORBSingleton");
        // Échouer vite plutôt que d'enchaîner les tentatives internes de JacORB
        // (la résilience est gérée explicitement, ici et dans la saga).
        props.setProperty("jacorb.retries", "0");
        props.setProperty("jacorb.retry_interval", "200");
        props.setProperty("jacorb.connection.client.connect_timeout",
                String.valueOf(p.connectTimeout().toMillis()));
        props.setProperty("jacorb.connection.client.pending_reply_timeout",
                String.valueOf(p.replyTimeout().toMillis()));
        props.setProperty("jacorb.log.default.verbosity", "1");
        return props;
    }

    /**
     * Exécute un appel distant avec gestion de la reconnexion.
     *
     * @param operation  nom pour les journaux
     * @param idempotent {@code true} si l'opération peut être rejouée sans effet de bord
     */
    public <T> T invoke(String operation, boolean idempotent, CorbaCall<T> call) throws NotAvailable {
        RailBooking ref = resolve();
        try {
            return call.apply(ref);
        } catch (COMM_FAILURE | TRANSIENT | OBJECT_NOT_EXIST | INV_OBJREF e) {
            invalidate(ref);
            boolean notExecuted = e.completed.value() == CompletionStatus._COMPLETED_NO;
            if (!idempotent && !notExecuted) {
                throw unavailable(operation, e);
            }
            log.warn("rail {} : {} ({}), relecture de l'IOR et nouvelle tentative",
                    operation, e.getClass().getSimpleName(), completion(e));
            try {
                return call.apply(resolve());
            } catch (SystemException retryFailure) {
                invalidate(null);
                throw unavailable(operation, retryFailure);
            }
        } catch (TIMEOUT e) {
            throw unavailable(operation, e);
        } catch (SystemException e) {
            throw unavailable(operation, e);
        }
    }

    /** Sonde de santé : {@code _non_existent()} fait un aller-retour IIOP réel. */
    public boolean ping() {
        try {
            return !resolve()._non_existent();
        } catch (RuntimeException e) {
            invalidate(null);
            return false;
        }
    }

    public String currentIor() {
        return currentIor;
    }

    private synchronized RailBooking resolve() {
        if (reference != null) {
            return reference;
        }
        String ior = readIor();
        try {
            org.omg.CORBA.Object obj = orb.string_to_object(ior);
            reference = RailBookingHelper.narrow(obj);
            currentIor = ior;
            log.info("Référence CORBA RailBooking obtenue ({}…)", ior.substring(0, Math.min(40, ior.length())));
            return reference;
        } catch (BAD_PARAM e) {
            throw new OperatorUnavailableException("IOR ferroviaire invalide", e);
        } catch (SystemException e) {
            throw unavailable("narrow", e);
        }
    }

    private synchronized void invalidate(RailBooking stale) {
        if (stale == null || stale == reference) {
            if (reference != null) {
                reference._release();
            }
            reference = null;
        }
    }

    private String readIor() {
        if (properties.ior() != null && !properties.ior().isBlank()) {
            return properties.ior().trim();
        }
        Path file = Path.of(properties.iorFile());
        try {
            String ior = Files.readString(file, StandardCharsets.US_ASCII).trim();
            if (!ior.startsWith("IOR:")) {
                throw new OperatorUnavailableException("Fichier IOR vide ou invalide : " + file);
            }
            return ior;
        } catch (IOException e) {
            throw new OperatorUnavailableException(
                    "IOR ferroviaire introuvable (" + file + ") — le serveur CORBA est-il démarré ?", e);
        }
    }

    private static OperatorUnavailableException unavailable(String operation, SystemException e) {
        return new OperatorUnavailableException(
                "Opérateur ferroviaire injoignable (" + operation + " : "
                        + e.getClass().getSimpleName() + ", " + completion(e) + ")", e);
    }

    private static String completion(SystemException e) {
        return switch (e.completed.value()) {
            case CompletionStatus._COMPLETED_YES -> "COMPLETED_YES";
            case CompletionStatus._COMPLETED_NO -> "COMPLETED_NO";
            default -> "COMPLETED_MAYBE";
        };
    }

    @PreDestroy
    void shutdown() {
        orb.shutdown(false);
    }
}
