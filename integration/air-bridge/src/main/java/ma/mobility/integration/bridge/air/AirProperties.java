package ma.mobility.integration.bridge.air;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * @param endpoint       URL du service SOAP (dans le réseau Docker : http://air:8080/ws)
 * @param connectTimeout délai max d'ouverture de connexion
 * @param readTimeout    délai max d'attente de la réponse SOAP
 */
@ConfigurationProperties(prefix = "air")
public record AirProperties(String endpoint, Duration connectTimeout, Duration readTimeout) {

    public AirProperties {
        if (endpoint == null || endpoint.isBlank()) endpoint = "http://localhost:8081/ws";
        if (connectTimeout == null) connectTimeout = Duration.ofSeconds(3);
        if (readTimeout == null) readTimeout = Duration.ofSeconds(5);
    }
}
