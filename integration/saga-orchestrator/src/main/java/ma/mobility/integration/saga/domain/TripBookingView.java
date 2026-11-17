package ma.mobility.integration.saga.domain;

import ma.mobility.integration.canonical.TransportMode;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Vue immuable d'un dossier de voyage (réponse d'API et lecture par la saga). */
public record TripBookingView(
        UUID id,
        SagaStatus status,
        String travellerId,
        String failureReason,
        Instant confirmDeadline,
        Instant createdAt,
        Instant updatedAt,
        List<LegView> legs) {

    public record LegView(
            int seq,
            TransportMode mode,
            String offerId,
            int seats,
            String holdId,
            String bookingRef,
            LegStatus status,
            String lastError,
            Instant holdAttemptedAt) {
    }

    public static TripBookingView of(TripBooking b) {
        return new TripBookingView(b.getId(), b.getStatus(), b.getTravellerId(), b.getFailureReason(),
                b.getConfirmDeadline(), b.getCreatedAt(), b.getUpdatedAt(),
                b.getLegs().stream().map(l -> new LegView(l.getSeq(), l.getMode(), l.getOfferId(), l.getSeats(),
                        l.getHoldId(), l.getBookingRef(), l.getStatus(), l.getLastError(), l.getHoldAttemptedAt()))
                        .toList());
    }
}
