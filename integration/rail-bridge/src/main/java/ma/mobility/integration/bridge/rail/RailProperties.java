package ma.mobility.integration.bridge.rail;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Configuration du client CORBA.
 *
 * @param iorFile        fichier IOR publié par le serveur (volume partagé {@code ./ior})
 * @param ior            IOR en ligne ; prioritaire sur {@code iorFile} s'il est renseigné
 * @param replyTimeout   délai max d'attente d'une réponse IIOP
 * @param connectTimeout délai max d'ouverture de la connexion TCP vers l'ORB serveur
 */
@ConfigurationProperties(prefix = "rail")
public record RailProperties(
        String iorFile,
        String ior,
        Duration replyTimeout,
        Duration connectTimeout) {

    public RailProperties {
        if (iorFile == null || iorFile.isBlank()) iorFile = "/ior/RailBooking.ior";
        if (replyTimeout == null) replyTimeout = Duration.ofSeconds(5);
        if (connectTimeout == null) connectTimeout = Duration.ofSeconds(3);
    }
}
