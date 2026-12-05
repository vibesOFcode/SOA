package ma.mobility.integration.carsharing;

import ma.mobility.integration.canonical.Holds.CancelResponse;
import ma.mobility.integration.canonical.Holds.CancelStatus;
import ma.mobility.integration.canonical.Holds.ConfirmResponse;
import ma.mobility.integration.canonical.Holds.HoldRequest;
import ma.mobility.integration.canonical.Holds.HoldResponse;
import ma.mobility.integration.canonical.Money;
import ma.mobility.integration.canonical.Offer;
import ma.mobility.integration.canonical.OfferId;
import ma.mobility.integration.canonical.TransportMode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class CarsharingService {

    static final String OPERATOR = "carsharing-service";
    private static final TransportMode MODE = TransportMode.CARSHARING;

    private final Map<String, Inventory> inventory = new LinkedHashMap<>();
    private final Map<String, Hold> holds = new LinkedHashMap<>();
    private final Map<String, String> bookingToHold = new LinkedHashMap<>();
    private final Map<String, IdempotencyEntry> idempotency = new LinkedHashMap<>();
    private final Clock clock;
    private final Duration holdTtl;

    public CarsharingService(Clock clock, @Value("${carsharing.hold-ttl:PT10M}") Duration holdTtl) {
        this.clock = clock;
        this.holdTtl = holdTtl;
        addOffer("CAR-ORY-001", "Paris-Orly", "Paris",
                "2026-11-15T15:30:00", "2026-11-15T16:15:00", 4500, 5);
        addOffer("CAR-CMN-001", "Casablanca", "Aéroport Mohammed V",
                "2026-11-15T10:30:00", "2026-11-15T11:00:00", 3000, 4);
        addOffer("CAR-RBA-001", "Rabat", "Aéroport de Rabat",
                "2026-11-15T10:30:00", "2026-11-15T11:00:00", 2500, 4);
    }

    public synchronized List<Offer> search(String origin, String destination, LocalDate date) {
        expireHolds();
        List<Offer> results = new ArrayList<>();
        for (Inventory item : inventory.values()) {
            Offer offer = item.offer;
            if (matches(origin, offer.origin())
                    && matches(destination, offer.destination())
                    && (date == null || date.equals(offer.departure().toLocalDate()))) {
                results.add(withAvailability(item));
            }
        }
        return List.copyOf(results);
    }

    public synchronized HoldResponse hold(HoldRequest request, String idempotencyKey) {
        if (request == null || request.seats() < 1) {
            throw new IllegalArgumentException("Le nombre de véhicules doit être strictement positif");
        }
        String offerRef = OfferId.operatorRefFor(request.offerId(), MODE);
        String fingerprint = offerRef + "#" + request.seats();
        String key = idempotencyKey == null || idempotencyKey.isBlank() ? null : idempotencyKey.trim();

        expireHolds();
        if (key != null) {
            IdempotencyEntry previous = idempotency.get(key);
            if (previous != null) {
                if (!previous.fingerprint.equals(fingerprint)) {
                    throw new IdempotencyConflictException(key);
                }
                return holdResponse(holds.get(previous.holdId));
            }
        }

        Inventory item = inventory.get(offerRef);
        if (item == null) {
            throw new NotAvailableException("Offre d'autopartage inconnue : " + offerRef);
        }
        if (item.available < request.seats()) {
            throw new NotAvailableException("Plus assez de véhicules sur " + offerRef
                    + " (demandé " + request.seats() + ", disponible " + item.available + ")");
        }

        item.available -= request.seats();
        String holdId = "HOLD-CARSHARING-" + UUID.randomUUID();
        Hold hold = new Hold(holdId, offerRef, request.seats(), clock.instant().plus(holdTtl));
        holds.put(holdId, hold);
        if (key != null) {
            idempotency.put(key, new IdempotencyEntry(fingerprint, holdId));
        }
        return holdResponse(hold);
    }

    public synchronized ConfirmResponse confirm(String holdId) {
        expireHolds();
        Hold hold = holds.get(holdId);
        if (hold == null) {
            throw new NotAvailableException("Maintien inconnu : " + holdId);
        }
        if (hold.status == HoldStatus.CONFIRMED) {
            return confirmResponse(hold);
        }
        if (hold.status != HoldStatus.HELD) {
            throw new NotAvailableException("Maintien expiré ou annulé : " + holdId);
        }

        hold.status = HoldStatus.CONFIRMED;
        hold.bookingRef = "BK-CARSHARING-" + UUID.randomUUID();
        bookingToHold.put(hold.bookingRef, hold.id);
        return confirmResponse(hold);
    }

    public synchronized CancelResponse cancel(String reference) {
        expireHolds();
        Hold hold = holds.get(reference);
        if (hold == null) {
            String holdId = bookingToHold.get(reference);
            hold = holdId == null ? null : holds.get(holdId);
        }
        if (hold == null || hold.status == HoldStatus.CANCELLED || hold.status == HoldStatus.EXPIRED) {
            return new CancelResponse(reference, MODE, CancelStatus.NOTHING_TO_CANCEL);
        }

        Inventory item = inventory.get(hold.offerRef);
        item.available += hold.seats;
        if (hold.status == HoldStatus.HELD) {
            hold.status = HoldStatus.CANCELLED;
            return new CancelResponse(reference, MODE, CancelStatus.HOLD_RELEASED);
        }

        hold.status = HoldStatus.CANCELLED;
        return new CancelResponse(reference, MODE, CancelStatus.BOOKING_CANCELLED);
    }

    public Duration holdTtl() {
        return holdTtl;
    }

    private void expireHolds() {
        var now = clock.instant();
        for (Hold hold : holds.values()) {
            if (hold.status == HoldStatus.HELD && !now.isBefore(hold.expiresAt)) {
                inventory.get(hold.offerRef).available += hold.seats;
                hold.status = HoldStatus.EXPIRED;
            }
        }
    }

    private HoldResponse holdResponse(Hold hold) {
        return new HoldResponse(hold.id, OfferId.of(MODE, hold.offerRef).toString(),
                MODE, hold.seats, hold.expiresAt);
    }

    private ConfirmResponse confirmResponse(Hold hold) {
        return new ConfirmResponse(hold.id, hold.bookingRef, MODE);
    }

    private Offer withAvailability(Inventory item) {
        Offer offer = item.offer;
        return new Offer(offer.offerId(), offer.mode(), offer.operator(), offer.origin(), offer.destination(),
                offer.departure(), offer.arrival(), offer.unitPrice(), item.available);
    }

    private void addOffer(String id, String origin, String destination, String departure, String arrival,
                          long priceMinor, int capacity) {
        Offer offer = new Offer(OfferId.of(MODE, id).toString(), MODE, OPERATOR, origin, destination,
                LocalDateTime.parse(departure), LocalDateTime.parse(arrival), Money.mad(priceMinor), capacity);
        inventory.put(id, new Inventory(offer, capacity));
    }

    private static boolean matches(String filter, String value) {
        return filter == null || filter.isBlank() || filter.trim().equalsIgnoreCase(value);
    }

    private enum HoldStatus {
        HELD,
        CONFIRMED,
        CANCELLED,
        EXPIRED
    }

    private static final class Inventory {
        private final Offer offer;
        private int available;

        private Inventory(Offer offer, int available) {
            this.offer = offer;
            this.available = available;
        }
    }

    private static final class Hold {
        private final String id;
        private final String offerRef;
        private final int seats;
        private final java.time.Instant expiresAt;
        private HoldStatus status = HoldStatus.HELD;
        private String bookingRef;

        private Hold(String id, String offerRef, int seats, java.time.Instant expiresAt) {
            this.id = id;
            this.offerRef = offerRef;
            this.seats = seats;
            this.expiresAt = expiresAt;
        }
    }

    private record IdempotencyEntry(String fingerprint, String holdId) {
    }

    public static class NotAvailableException extends RuntimeException {
        public NotAvailableException(String message) {
            super(message);
        }
    }

    public static class IdempotencyConflictException extends RuntimeException {
        public IdempotencyConflictException(String key) {
            super("Clé d'idempotence déjà utilisée avec une requête différente : " + key);
        }
    }
}
