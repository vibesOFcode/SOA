package ma.mobility.integration.bridge.core;

import ma.mobility.integration.canonical.Holds.CancelStatus;
import ma.mobility.integration.canonical.Offer;
import ma.mobility.integration.canonical.TransportMode;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;

/**
 * Port de sortie d'un bridge : l'adaptateur traduit le contrat canonique
 * vers UN protocole legacy (IIOP, SOAP…). C'est la seule classe qui « voit »
 * des types CORBA ou JAXB ; tout le reste de la plateforme ne manipule que
 * le modèle canonique (couche anti-corruption).
 *
 * <p>Contrat d'erreurs :</p>
 * <ul>
 *   <li>{@link NotAvailableException} — refus MÉTIER de l'opérateur (ne pas rejouer) ;</li>
 *   <li>{@link OperatorUnavailableException} — panne TECHNIQUE (rejouable).</li>
 * </ul>
 */
public interface OperatorAdapter {

    TransportMode mode();

    /** Nom logique de l'opérateur, reporté dans {@link Offer#operator()}. */
    String operatorName();

    /** Durée de vie d'un maintien côté opérateur (10 min selon la documentation du kit). */
    default Duration holdTtl() {
        return Duration.ofMinutes(10);
    }

    /** Recherche ; {@code date} peut être {@code null} (toutes dates). */
    List<Offer> search(String origin, String destination, LocalDate date);

    /** @param operatorRef identifiant BRUT de l'opérateur (sans préfixe de mode) */
    String hold(String operatorRef, int seats);

    String confirm(String holdId);

    /** Idempotent : un identifiant inconnu ou déjà annulé n'est pas une erreur. */
    CancelStatus cancel(String reference);
}
