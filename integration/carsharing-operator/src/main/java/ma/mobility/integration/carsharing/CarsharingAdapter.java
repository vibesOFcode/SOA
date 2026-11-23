package ma.mobility.integration.carsharing;

import ma.mobility.integration.bridge.core.NotAvailableException;
import ma.mobility.integration.bridge.core.OperatorAdapter;
import ma.mobility.integration.canonical.Holds.CancelStatus;
import ma.mobility.integration.canonical.Offer;
import ma.mobility.integration.canonical.OfferId;
import ma.mobility.integration.canonical.TransportMode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class CarsharingAdapter implements OperatorAdapter {

    private static final Logger log = LoggerFactory.getLogger(CarsharingAdapter.class);

    private static final String HOLD_PREFIX    = "HOLD-CARSHARING-";
    private static final String BOOKING_PREFIX = "BK-CARSHARING-";

    private final Clock clock;
    private final Map<String, HoldEntry> holds = new ConcurrentHashMap<>();
    private final Map<String, String> confirms  = new ConcurrentHashMap<>();
    private final Map<String, Integer> seats    = new ConcurrentHashMap<>();

    public CarsharingAdapter(Clock clock) {
        this.clock = clock;
        for (Offer offer : CarsharingCatalogue.ALL) {
            String operatorRef = OfferId.parse(offer.offerId()).operatorRef();
            seats.put(operatorRef, offer.seatsAvailable());
        }
        log.info("Autopartage initialisé avec {} offres", CarsharingCatalogue.ALL.size());
    }

    // -------------------------------------------------------------------------
    //  OperatorAdapter
    // -------------------------------------------------------------------------

    @Override
    public TransportMode mode() {
        return TransportMode.CARSHARING;
    }

    @Override
    public String operatorName() {
        return CarsharingCatalogue.OPERATOR;
    }

    @Override
    public Duration holdTtl() {
        return Duration.ofMinutes(10);
    }

    @Override
    public List<Offer> search(String origin, String destination, LocalDate date) {
        List<Offer> results = new ArrayList<>();
        for (Offer offer : CarsharingCatalogue.ALL) {
            if (!matches(offer, origin, destination, date)) {
                continue;
            }
            String operatorRef = OfferId.parse(offer.offerId()).operatorRef();
            int available = seats.getOrDefault(operatorRef, 0);
            if (available < 0) available = 0;
            results.add(withSeats(offer, available));
        }
        return results;
    }

    @Override
    public synchronized String hold(String operatorRef, int requestedSeats) {
        // Vérifier que l'offre existe dans le catalogue
        boolean found = CarsharingCatalogue.ALL.stream()
                .anyMatch(o -> OfferId.parse(o.offerId()).operatorRef().equals(operatorRef));
        if (!found) {
            throw new NotAvailableException(
                    "Offre autopartage inconnue : CARSHARING:" + operatorRef);
        }

        int available = seats.getOrDefault(operatorRef, 0);
        if (available < requestedSeats) {
            throw new NotAvailableException(
                    "Plus assez de places pour CARSHARING:" + operatorRef
                    + " (demandé=" + requestedSeats + ", disponible=" + available + ")");
        }

        seats.put(operatorRef, available - requestedSeats);
        String holdId = HOLD_PREFIX + UUID.randomUUID();
        Instant expiresAt = clock.instant().plus(holdTtl());
        holds.put(holdId, new HoldEntry(holdId, operatorRef, requestedSeats, expiresAt, HoldStatus.ACTIVE));

        log.debug("hold créé : {} x{} → {}, expire à {}", operatorRef, requestedSeats, holdId, expiresAt);
        return holdId;
    }

    @Override
    public synchronized String confirm(String holdId) {
        HoldEntry entry = holds.get(holdId);
        if (entry == null || entry.status() == HoldStatus.CANCELLED) {
            throw new NotAvailableException(
                    "Maintien inconnu ou déjà annulé : " + holdId);
        }
        if (entry.status() == HoldStatus.CONFIRMED) {
            return confirms.entrySet().stream()
                    .filter(e -> e.getValue().equals(holdId))
                    .map(Map.Entry::getKey)
                    .findFirst()
                    .orElseThrow(() -> new NotAvailableException("État incohérent pour " + holdId));
        }
        if (clock.instant().isAfter(entry.expiresAt())) {
            releaseHold(entry);
            throw new NotAvailableException(
                    "Maintien expiré : " + holdId + " (expiré à " + entry.expiresAt() + ")");
        }

        String bookingRef = BOOKING_PREFIX + UUID.randomUUID();
        holds.put(holdId, entry.withStatus(HoldStatus.CONFIRMED));
        confirms.put(bookingRef, holdId);

        log.debug("confirm {} → {}", holdId, bookingRef);
        return bookingRef;
    }

    @Override
    public synchronized CancelStatus cancel(String reference) {
        if (confirms.containsKey(reference)) {
            String holdId = confirms.remove(reference);
            HoldEntry entry = holds.get(holdId);
            if (entry != null && entry.status() != HoldStatus.CANCELLED) {
                releaseHold(entry);
                holds.put(holdId, entry.withStatus(HoldStatus.CANCELLED));
            }
            log.debug("cancel bookingRef {} → BOOKING_CANCELLED", reference);
            return CancelStatus.BOOKING_CANCELLED;
        }

        if (holds.containsKey(reference)) {
            HoldEntry entry = holds.get(reference);
            if (entry.status() == HoldStatus.CANCELLED) {
                return CancelStatus.NOTHING_TO_CANCEL;
            }
            if (entry.status() == HoldStatus.CONFIRMED) {
                confirms.entrySet().removeIf(e -> e.getValue().equals(reference));
            }
            releaseHold(entry);
            holds.put(reference, entry.withStatus(HoldStatus.CANCELLED));
            log.debug("cancel holdId {} → HOLD_RELEASED", reference);
            return CancelStatus.HOLD_RELEASED;
        }

        log.debug("cancel {} → NOTHING_TO_CANCEL", reference);
        return CancelStatus.NOTHING_TO_CANCEL;
    }

    // -------------------------------------------------------------------------
    //  Nettoyage des maintiens expirés
    // -------------------------------------------------------------------------

    @Scheduled(fixedDelay = 60_000)
    public synchronized void purgeExpiredHolds() {
        Instant now = clock.instant();
        int count = 0;
        for (Map.Entry<String, HoldEntry> entry : holds.entrySet()) {
            HoldEntry h = entry.getValue();
            if (h.status() == HoldStatus.ACTIVE && now.isAfter(h.expiresAt())) {
                releaseHold(h);
                holds.put(entry.getKey(), h.withStatus(HoldStatus.CANCELLED));
                count++;
            }
        }
        if (count > 0) {
            log.info("Purge : {} maintien(s) expiré(s) libéré(s)", count);
        }
    }

    // -------------------------------------------------------------------------
    //  Méthodes internes
    // -------------------------------------------------------------------------

    private void releaseHold(HoldEntry entry) {
        seats.merge(entry.operatorRef(), entry.seats(), Integer::sum);
    }

    private static Offer withSeats(Offer offer, int available) {
        return new Offer(offer.offerId(), offer.mode(), offer.operator(),
                offer.origin(), offer.destination(),
                offer.departure(), offer.arrival(),
                offer.unitPrice(), available);
    }

    private static boolean matches(Offer offer, String origin, String destination, LocalDate date) {
        if (origin != null && !origin.isBlank()
                && !offer.origin().equalsIgnoreCase(origin.trim())) {
            return false;
        }
        if (destination != null && !destination.isBlank()
                && !offer.destination().equalsIgnoreCase(destination.trim())) {
            return false;
        }
        if (date != null && !offer.departure().toLocalDate().equals(date)) {
            return false;
        }
        return true;
    }

    // -------------------------------------------------------------------------
    //  Types internes
    // -------------------------------------------------------------------------

    enum HoldStatus { ACTIVE, CONFIRMED, CANCELLED }

    record HoldEntry(String holdId, String operatorRef, int seats,
                     Instant expiresAt, HoldStatus status) {
        HoldEntry withStatus(HoldStatus newStatus) {
            return new HoldEntry(holdId, operatorRef, seats, expiresAt, newStatus);
        }
    }
}
