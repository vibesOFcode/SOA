package ma.mobility.integration.saga.orchestration;

import ma.mobility.integration.saga.domain.SagaStatus;
import ma.mobility.integration.saga.domain.SagaStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.EnumSet;
import java.util.UUID;

/**
 * Reprise des sagas interrompues :
 * <ul>
 *   <li>compensation restée incomplète (opérateur en panne pendant le cancel) -> on rejoue ;</li>
 *   <li>saga figée en STARTED/HOLDING/CONFIRMING (crash de l'orchestrateur) -> on compense.
 *       Choix prudent (« backward recovery ») : sans réponse, on ne sait pas si les maintiens
 *       sont encore valides, et ils expirent de toute façon au bout de 10 min.</li>
 * </ul>
 * Limite : en déploiement multi-instances, il faudrait un verrou (bail) par saga.
 */
@Component
@ConditionalOnProperty(prefix = "integration.saga.recovery", name = "enabled", havingValue = "true", matchIfMissing = true)
public class SagaRecovery {

    private static final Logger log = LoggerFactory.getLogger(SagaRecovery.class);

    private static final EnumSet<SagaStatus> IN_FLIGHT =
            EnumSet.of(SagaStatus.STARTED, SagaStatus.HOLDING, SagaStatus.CONFIRMING);
    private static final EnumSet<SagaStatus> COMPENSATING =
            EnumSet.of(SagaStatus.COMPENSATING, SagaStatus.CANCELLING);

    private final SagaStore store;
    private final TripBookingSaga saga;
    private final SagaProperties properties;
    private final Clock clock;

    public SagaRecovery(SagaStore store, TripBookingSaga saga, SagaProperties properties, Clock clock) {
        this.store = store;
        this.saga = saga;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${integration.saga.recovery.interval:30000}",
            initialDelayString = "${integration.saga.recovery.initial-delay:15000}")
    public void recover() {
        var before = clock.instant().minus(properties.staleAfter());
        for (UUID id : store.findStale(COMPENSATING, before)) {
            safely(id, () -> saga.runCompensation(id));
        }
        for (UUID id : store.findStale(IN_FLIGHT, before)) {
            safely(id, () -> saga.compensate(id, "Saga interrompue (reprise automatique)"));
        }
    }

    private void safely(UUID id, Runnable action) {
        try {
            log.info("Reprise de la saga {}", id);
            action.run();
        } catch (RuntimeException e) {
            log.warn("Reprise de la saga {} en échec : {}", id, e.getMessage());
        }
    }
}
