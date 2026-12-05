package ma.mobility.integration.saga.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import ma.mobility.integration.saga.events.OutboxEvent;
import ma.mobility.integration.saga.events.OutboxRepository;
import ma.mobility.integration.saga.events.SagaEvent;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/**
 * Journal de saga. Chaque changement d'état est une PETITE transaction locale
 * qui écrit, atomiquement, le nouvel état ET les événements (outbox).
 * Aucun appel distant n'est fait sous transaction : on ne tient jamais de verrou
 * de base pendant un appel IIOP ou SOAP.
 */
@Component
public class SagaStore {

    private final TripBookingRepository bookings;
    private final OutboxRepository outbox;
    private final ObjectMapper json;
    private final Clock clock;
    private final Tracer tracer;

    public SagaStore(TripBookingRepository bookings, OutboxRepository outbox, ObjectMapper json, Clock clock,
                     org.springframework.beans.factory.ObjectProvider<Tracer> tracer) {
        this.bookings = bookings;
        this.outbox = outbox;
        this.json = json;
        this.clock = clock;
        this.tracer = tracer.getIfAvailable(() -> Tracer.NOOP);
    }

    @Transactional
    public TripBookingView create(TripBooking booking, SagaEvent event) {
        bookings.saveAndFlush(booking);
        append(event);
        return TripBookingView.of(booking);
    }

    /** Charge, modifie, enregistre ; la mutation renvoie les événements à publier. */
    @Transactional
    public TripBookingView update(UUID id, Function<TripBooking, List<SagaEvent>> mutation) {
        TripBooking booking = bookings.findById(id)
                .orElseThrow(() -> new BookingNotFoundException(id));
        List<SagaEvent> events = mutation.apply(booking);
        booking.touch(clock.instant());
        bookings.save(booking);
        events.forEach(this::append);
        return TripBookingView.of(booking);
    }

    @Transactional(readOnly = true)
    public TripBookingView get(UUID id) {
        return bookings.findById(id).map(TripBookingView::of).orElseThrow(() -> new BookingNotFoundException(id));
    }

    @Transactional(readOnly = true)
    public Optional<TripBooking> findByIdempotencyKey(String key) {
        return bookings.findByIdempotencyKey(key);
    }

    @Transactional(readOnly = true)
    public List<UUID> findStale(Collection<SagaStatus> statuses, Instant before) {
        return bookings.findTop50ByStatusInAndUpdatedAtBeforeOrderByUpdatedAtAsc(statuses, before)
                .stream().map(TripBooking::getId).toList();
    }

    private void append(SagaEvent event) {
        try {
            outbox.save(new OutboxEvent(event.eventId(), event.bookingId(), event.type().name(),
                    json.writeValueAsString(event), event.occurredAt(), currentTraceId()));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Sérialisation de l'événement impossible", e);
        }
    }

    private String currentTraceId() {
        Span span = tracer.currentSpan();
        return span == null ? null : span.context().traceId();
    }

    public static class BookingNotFoundException extends RuntimeException {
        public BookingNotFoundException(UUID id) {
            super("Dossier de voyage inconnu : " + id);
        }
    }
}
