package ma.mobility.integration.saga.operator;

import ma.mobility.integration.canonical.TransportMode;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;

/**
 * Registre des opérateurs : pour chaque mode, l'URL de base de son API canonique
 * (bridge CORBA, bridge SOAP, ou microservice d'autopartage natif).
 * Un mode sans URL est considéré comme non déployé.
 */
@ConfigurationProperties(prefix = "integration")
public record OperatorProperties(Map<TransportMode, String> operators,
                                 Duration connectTimeout,
                                 Duration readTimeout) {

    public OperatorProperties {
        Map<TransportMode, String> clean = new EnumMap<>(TransportMode.class);
        if (operators != null) {
            operators.forEach((mode, url) -> {
                if (url != null && !url.isBlank()) clean.put(mode, url.replaceAll("/+$", ""));
            });
        }
        operators = Map.copyOf(clean);
        if (connectTimeout == null) connectTimeout = Duration.ofSeconds(2);
        if (readTimeout == null) readTimeout = Duration.ofSeconds(8);
    }

    public boolean isEnabled(TransportMode mode) {
        return operators.containsKey(mode);
    }
}
