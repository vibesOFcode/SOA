package ma.mobility.integration.saga.orchestration;

import ma.mobility.integration.canonical.Holds.ConfirmResponse;
import ma.mobility.integration.canonical.Holds.HoldResponse;
import ma.mobility.integration.canonical.OfferId;
import ma.mobility.integration.canonical.TransportMode;
import ma.mobility.integration.saga.domain.BookingLeg;
import ma.mobility.integration.saga.domain.LegStatus;
import ma.mobility.integration.saga.domain.SagaStatus;
import ma.mobility.integration.saga.domain.SagaStore;
import ma.mobility.integration.saga.domain.TripBooking;
import ma.mobility.integration.saga.domain.TripBookingView;
import ma.mobility.integration.saga.domain.TripBookingView.LegView;
import ma.mobility.integration.saga.events.SagaEvent;
import ma.mobility.integration.saga.events.SagaEventType;
import ma.mobility.integration.saga.operator.OperatorBusinessException;
import ma.mobility.integration.saga.operator.OperatorClient;
import ma.mobility.integration.saga.operator.OperatorTechnicalException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Orchestrateur de la saga « réservation multimodale ».
 *
 * <pre>
 *  Phase 1 (hold)    : hold(étape 1) -> hold(étape 2) -> …        échec -> compensation
 *  Phase 2 (confirm) : confirm(étape 1) -> confirm(étape 2) -> …  échec -> compensation
 *  Compensation      : cancel des étapes engagées, en ordre inverse (idempotent, repris si panne)
 * </pre>
 *
 * Choix : ORCHESTRATION (un pilote central, état explicite, compensation déterministe)
 * plutôt que chorégraphie — voir docs/adr/0003-saga-orchestration.md.
 */
@Service
public class TripBookingSaga {

    private static final Logger log = LoggerFactory.getLogger(TripBookingSaga.class);

    private final SagaStore store;
    private final OperatorClient operators;
    private final SagaProperties properties;
    private final Clock clock;

    public TripBookingSaga(SagaStore store, OperatorClient operators, SagaProperties properties, Clock clock) {
        this.store = store;
        this.operators = operators;
        this.properties = properties;
        this.clock = clock;
    }

    /** Une étape demandée par le client. */
    public record LegCommand(String offerId, int seats) {
    }

    // ------------------------------------------------------------------
    //  Entrée
    // ------------------------------------------------------------------

    /**
     * Réserve un voyage multimodal. Idempotent si {@code idempotencyKey} est fourni :
     * un rejeu renvoie le dossier existant au lieu de relancer une saga.
     */
    public TripBookingView book(String travellerId, List<LegCommand> legs, String idempotencyKey) {
        List<OfferId> offerIds = validate(legs);
        String fingerprint = fingerprint(travellerId, legs);

        if (idempotencyKey != null) {
            var existing = store.findByIdempotencyKey(idempotencyKey);
            if (existing.isPresent()) {
                return replay(existing.get(), fingerprint);
            }
        }

        UUID id = UUID.randomUUID();
        Instant now = clock.instant();
        TripBooking booking = new TripBooking(id, idempotencyKey, fingerprint, travellerId, now);
        for (int i = 0; i < legs.size(); i++) {
            booking.addLeg(new BookingLeg(i + 1, offerIds.get(i).mode(), offerIds.get(i).toString(), legs.get(i).seats()));
        }
        try {
            store.create(booking, SagaEvent.saga(SagaEventType.SAGA_STARTED, id, travellerId, null, now));
        } catch (DataIntegrityViolationException race) {
            // même clé soumise en parallèle : l'autre requête a gagné
            return replay(store.findByIdempotencyKey(idempotencyKey).orElseThrow(() -> race), fingerprint);
        }
        log.info("Saga {} démarrée : {}", id, offerIds);
        return execute(id);
    }

    /** Annulation par le voyageur d'un voyage confirmé (idempotente). */
    public TripBookingView cancel(UUID id) {
        TripBookingView view = store.get(id);
        switch (view.status()) {
            case CANCELLED, COMPENSATED:
                return view;
            case CANCELLING:
                return runCompensation(id);
            case CONFIRMED:
                store.update(id, b -> {
                    b.transition(SagaStatus.CANCELLING, clock.instant());
                    return List.of(SagaEvent.saga(SagaEventType.TRIP_CANCELLATION_REQUESTED, id,
                            b.getTravellerId(), null, clock.instant()));
                });
                return runCompensation(id);
            default:
                throw new IllegalStateException("Le dossier " + id + " est en cours de traitement ("
                        + view.status() + ") et ne peut pas être annulé maintenant");
        }
    }

    public TripBookingView get(UUID id) {
        return store.get(id);
    }

    // ------------------------------------------------------------------
    //  Déroulement
    // ------------------------------------------------------------------

    TripBookingView execute(UUID id) {
        TripBookingView view = store.update(id, b -> {
            b.transition(SagaStatus.HOLDING, clock.instant());
            return List.of();
        });

        // ---- Phase 1 : maintiens -------------------------------------
        for (LegView leg : view.legs()) {
            try {
                HoldResponse hold = operators.hold(leg.mode(), leg.offerId(), leg.seats(), holdKey(id, leg.seq()));
                view = updateLeg(id, leg.seq(), (b, l) -> {
                    l.setHoldId(hold.holdId());
                    l.setStatus(LegStatus.HELD);
                    l.setHoldAttemptedAt(clock.instant());
                    if (b.getConfirmDeadline() == null) {
                        // le 1er maintien fixe l'échéance de toute la phase confirm
                        b.setConfirmDeadline(clock.instant().plus(properties.holdTtl())
                                .minus(properties.confirmSafetyMargin()));
                    }
                    return event(SagaEventType.LEG_HELD, b, l, hold.holdId(), null);
                });
            } catch (OperatorBusinessException e) {
                markLegFailed(id, leg.seq(), LegStatus.HOLD_REJECTED, SagaEventType.LEG_HOLD_FAILED, e);
                return compensate(id, "Étape " + leg.seq() + " (" + leg.mode() + ") refusée : " + e.getMessage());
            } catch (OperatorTechnicalException e) {
                markLegFailed(id, leg.seq(), LegStatus.HOLD_UNCERTAIN, SagaEventType.LEG_HOLD_FAILED, e);
                return compensate(id, "Étape " + leg.seq() + " (" + leg.mode() + ") indisponible : " + e.getMessage());
            }
        }

        // ---- Phase 2 : confirmations ---------------------------------
        view = store.update(id, b -> {
            b.transition(SagaStatus.CONFIRMING, clock.instant());
            return List.of();
        });
        for (LegView leg : view.legs()) {
            if (view.confirmDeadline() != null && clock.instant().isAfter(view.confirmDeadline())) {
                return compensate(id, "Fenêtre de maintien dépassée avant la confirmation de l'étape " + leg.seq());
            }
            try {
                ConfirmResponse confirm = operators.confirm(leg.mode(), leg.holdId());
                updateLeg(id, leg.seq(), (b, l) -> {
                    l.setBookingRef(confirm.bookingRef());
                    l.setStatus(LegStatus.CONFIRMED);
                    return event(SagaEventType.LEG_CONFIRMED, b, l, confirm.bookingRef(), null);
                });
            } catch (OperatorBusinessException e) {
                markLegFailed(id, leg.seq(), LegStatus.CONFIRM_REJECTED, SagaEventType.LEG_CONFIRM_FAILED, e);
                return compensate(id, "Confirmation de l'étape " + leg.seq() + " refusée : " + e.getMessage());
            } catch (OperatorTechnicalException e) {
                markLegFailed(id, leg.seq(), LegStatus.CONFIRM_UNCERTAIN, SagaEventType.LEG_CONFIRM_FAILED, e);
                return compensate(id, "Confirmation de l'étape " + leg.seq() + " incertaine : " + e.getMessage());
            }
        }

        log.info("Saga {} confirmée", id);
        return store.update(id, b -> {
            b.transition(SagaStatus.CONFIRMED, clock.instant());
            return List.of(SagaEvent.saga(SagaEventType.SAGA_CONFIRMED, id, b.getTravellerId(), null, clock.instant()));
        });
    }

    /** Passe en compensation (si ce n'est déjà fait) puis annule les étapes engagées. */
    public TripBookingView compensate(UUID id, String reason) {
        log.warn("Saga {} : compensation — {}", id, reason);
        store.update(id, b -> {
            if (b.getStatus() == SagaStatus.COMPENSATING || b.getStatus() == SagaStatus.CANCELLING) {
                return List.of();
            }
            b.transition(SagaStatus.COMPENSATING, clock.instant());
            b.setFailureReason(reason);
            return List.of(SagaEvent.saga(SagaEventType.SAGA_COMPENSATING, id, b.getTravellerId(), reason, clock.instant()));
        });
        return runCompensation(id);
    }

    /**
     * Annule, en ORDRE INVERSE, chaque étape encore engagée. Une panne pendant
     * l'annulation laisse la saga en COMPENSATING : {@link SagaRecovery} la reprendra.
     * Rejouer est sûr car {@code cancel} est idempotent chez les deux legacy.
     */
    public TripBookingView runCompensation(UUID id) {
        TripBookingView view = store.get(id);
        List<LegView> legs = new ArrayList<>(view.legs());
        Collections.reverse(legs);
        boolean complete = true;

        for (LegView leg : legs) {
            if (!leg.status().needsCompensation()) {
                if (leg.status() == LegStatus.PENDING) {
                    updateLeg(id, leg.seq(), (b, l) -> {
                        l.setStatus(LegStatus.SKIPPED);
                        return List.of();
                    });
                }
                continue;
            }
            try {
                CompensationResult result = compensateLeg(id, leg);
                updateLeg(id, leg.seq(), (b, l) -> {
                    l.setStatus(result.status());
                    if (result.bookingRef() != null) l.setBookingRef(result.bookingRef());
                    // maintien retrouvé pendant la compensation d'un hold incertain : on le garde pour l'audit
                    if (l.getHoldId() == null && result.status() == LegStatus.RELEASED) l.setHoldId(result.reference());
                    l.setLastError(null);
                    return event(SagaEventType.LEG_COMPENSATED, b, l, result.reference(), result.status().name());
                });
            } catch (OperatorTechnicalException e) {
                complete = false;
                updateLeg(id, leg.seq(), (b, l) -> {
                    l.setLastError(e.getMessage());
                    return event(SagaEventType.LEG_COMPENSATION_FAILED, b, l, null, e.getMessage());
                });
            }
        }

        if (!complete) {
            log.warn("Saga {} : compensation incomplète, nouvelle tentative programmée", id);
            return store.get(id);
        }
        return store.update(id, b -> {
            boolean cancellation = b.getStatus() == SagaStatus.CANCELLING;
            SagaStatus finalStatus = cancellation ? SagaStatus.CANCELLED : SagaStatus.COMPENSATED;
            if (b.getStatus() == finalStatus) {
                return List.of();
            }
            b.transition(finalStatus, clock.instant());
            return List.of(SagaEvent.saga(cancellation ? SagaEventType.TRIP_CANCELLED : SagaEventType.SAGA_COMPENSATED,
                    id, b.getTravellerId(), b.getFailureReason(), clock.instant()));
        });
    }

    private record CompensationResult(LegStatus status, String reference, String bookingRef) {
    }

    /** Action compensatoire adaptée à ce que l'on sait (ou ignore) de l'étape. */
    private CompensationResult compensateLeg(UUID id, LegView leg) {
        TransportMode mode = leg.mode();
        switch (leg.status()) {
            case HELD, CONFIRM_REJECTED -> {
                operators.cancel(mode, leg.holdId());
                return new CompensationResult(LegStatus.RELEASED, leg.holdId(), null);
            }
            case CONFIRMED -> {
                operators.cancel(mode, leg.bookingRef());
                return new CompensationResult(LegStatus.CANCELLED, leg.bookingRef(), null);
            }
            case CONFIRM_UNCERTAIN -> {
                // Le confirm a peut-être abouti : le bridge le rend idempotent, on récupère
                // donc la bookingRef s'il existe, puis on l'annule.
                try {
                    String ref = operators.confirm(mode, leg.holdId()).bookingRef();
                    operators.cancel(mode, ref);
                    return new CompensationResult(LegStatus.CANCELLED, ref, ref);
                } catch (OperatorBusinessException notConfirmed) {
                    operators.cancel(mode, leg.holdId());
                    return new CompensationResult(LegStatus.RELEASED, leg.holdId(), null);
                }
            }
            case HOLD_UNCERTAIN -> {
                Instant attempted = leg.holdAttemptedAt() != null ? leg.holdAttemptedAt() : Instant.EPOCH;
                if (clock.instant().isAfter(attempted.plus(properties.holdTtl()))) {
                    // un éventuel maintien a expiré de lui-même chez l'opérateur
                    return new CompensationResult(LegStatus.SKIPPED, null, null);
                }
                // Même clé d'idempotence : le bridge renvoie le maintien s'il a été créé.
                try {
                    String holdId = operators.hold(mode, leg.offerId(), leg.seats(), holdKey(id, leg.seq())).holdId();
                    operators.cancel(mode, holdId);
                    return new CompensationResult(LegStatus.RELEASED, holdId, null);
                } catch (OperatorBusinessException nothingHeld) {
                    return new CompensationResult(LegStatus.SKIPPED, null, null);
                }
            }
            default -> {
                return new CompensationResult(LegStatus.SKIPPED, null, null);
            }
        }
    }

    // ------------------------------------------------------------------
    //  Utilitaires
    // ------------------------------------------------------------------

    @FunctionalInterface
    private interface LegMutation {
        List<SagaEvent> apply(TripBooking booking, BookingLeg leg);
    }

    private TripBookingView updateLeg(UUID id, int seq, LegMutation mutation) {
        return store.update(id, b -> mutation.apply(b, b.leg(seq)));
    }

    private void markLegFailed(UUID id, int seq, LegStatus status, SagaEventType type, RuntimeException e) {
        updateLeg(id, seq, (b, l) -> {
            l.setStatus(status);
            l.setLastError(e.getMessage());
            if (status == LegStatus.HOLD_UNCERTAIN) l.setHoldAttemptedAt(clock.instant());
            return event(type, b, l, null, e.getMessage());
        });
    }

    private List<SagaEvent> event(SagaEventType type, TripBooking b, BookingLeg l, String reference, String reason) {
        return List.of(SagaEvent.leg(type, b.getId(), b.getTravellerId(), l.getSeq(), l.getMode(),
                reference, reason, clock.instant()));
    }

    /** Clé d'idempotence DÉTERMINISTE d'un hold : identique à chaque rejeu de la même étape. */
    static String holdKey(UUID bookingId, int seq) {
        return bookingId + ":" + seq;
    }

    private List<OfferId> validate(List<LegCommand> legs) {
        if (legs == null || legs.isEmpty()) {
            throw new IllegalArgumentException("Au moins une étape est requise");
        }
        List<OfferId> ids = new ArrayList<>();
        for (LegCommand leg : legs) {
            OfferId id = OfferId.parse(leg.offerId());
            if (!operators.isEnabled(id.mode())) {
                throw new IllegalArgumentException("Aucun opérateur " + id.mode() + " n'est déployé");
            }
            if (leg.seats() <= 0) {
                throw new IllegalArgumentException("Nombre de places invalide pour " + leg.offerId());
            }
            ids.add(id);
        }
        return ids;
    }

    private static String fingerprint(String travellerId, List<LegCommand> legs) {
        return travellerId + "|" + legs.stream().map(l -> l.offerId() + "x" + l.seats())
                .collect(Collectors.joining(","));
    }

    private TripBookingView replay(TripBooking existing, String fingerprint) {
        if (!existing.getRequestFingerprint().equals(fingerprint)) {
            throw new IdempotencyConflictException(existing.getIdempotencyKey());
        }
        log.info("Rejeu idempotent de la réservation {}", existing.getId());
        return TripBookingView.of(existing);
    }

    public static class IdempotencyConflictException extends RuntimeException {
        public IdempotencyConflictException(String key) {
            super("Clé d'idempotence déjà utilisée pour une autre réservation : " + key);
        }
    }
}
