package ma.mobility.integration.notification;

import java.time.Instant;
import java.util.UUID;

public record SagaEvent(
        UUID eventId,
        String type,
        UUID bookingId,
        String travellerId,
        Integer legSeq,
        String mode,
        String reference,
        String reason,
        Instant occurredAt) {
}
