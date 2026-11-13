package ma.mobility.integration.saga.events;

import ma.mobility.integration.canonical.TransportMode;

import java.time.Instant;
import java.util.UUID;

/**
 * Événement publié sur Kafka (topic {@code mobility.saga.events}, clé = bookingId,
 * donc ordonné par réservation). Consommé notamment par le service de notifications.
 *
 * @param legSeq    étape concernée, ou {@code null} pour un événement de saga
 * @param reference holdId / bookingRef concerné, le cas échéant
 */
public record SagaEvent(
        UUID eventId,
        SagaEventType type,
        UUID bookingId,
        String travellerId,
        Integer legSeq,
        TransportMode mode,
        String reference,
        String reason,
        Instant occurredAt) {

    public static SagaEvent saga(SagaEventType type, UUID bookingId, String travellerId, String reason, Instant at) {
        return new SagaEvent(UUID.randomUUID(), type, bookingId, travellerId, null, null, null, reason, at);
    }

    public static SagaEvent leg(SagaEventType type, UUID bookingId, String travellerId, int seq, TransportMode mode,
                                String reference, String reason, Instant at) {
        return new SagaEvent(UUID.randomUUID(), type, bookingId, travellerId, seq, mode, reference, reason, at);
    }
}
