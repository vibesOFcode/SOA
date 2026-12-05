package ma.mobility.integration.saga.orchestration;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * @param holdTtl               durée de vie d'un maintien chez les opérateurs (10 min, cf. doc du kit)
 * @param confirmSafetyMargin   marge : on n'entame plus de confirm passé (1er hold + TTL - marge)
 * @param staleAfter            une saga non terminée sans activité depuis ce délai est reprise
 */
@ConfigurationProperties(prefix = "integration.saga")
public record SagaProperties(Duration holdTtl, Duration confirmSafetyMargin, Duration staleAfter) {

    public SagaProperties {
        if (holdTtl == null) holdTtl = Duration.ofMinutes(10);
        if (confirmSafetyMargin == null) confirmSafetyMargin = Duration.ofMinutes(2);
        if (staleAfter == null) staleAfter = Duration.ofMinutes(2);
    }
}
