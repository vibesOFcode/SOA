package ma.mobility.integration.notification;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NotificationServiceTest {
    NotificationRepository repository;
    NotificationService service;

    @BeforeEach
    void setUp() {
        repository = Mockito.mock(NotificationRepository.class);
        service = new NotificationService(
                repository,
                Clock.fixed(Instant.parse("2026-11-23T12:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void storesConfirmedEvent() {
        UUID eventId = UUID.randomUUID();
        UUID bookingId = UUID.randomUUID();
        SagaEvent event = new SagaEvent(eventId, "SAGA_CONFIRMED", bookingId,
                "voyageur-42", null, null, null, null,
                Instant.parse("2026-11-23T12:00:00Z"));

        when(repository.existsById(eventId)).thenReturn(false);

        assertThat(service.accept(event)).isTrue();
        verify(repository).saveAndFlush(any(NotificationEntity.class));
    }

    @Test
    void duplicateEventIsIgnored() {
        UUID eventId = UUID.randomUUID();
        UUID bookingId = UUID.randomUUID();
        SagaEvent event = new SagaEvent(eventId, "TRIP_CANCELLED", bookingId,
                "voyageur-42", null, null, null, null,
                Instant.parse("2026-11-23T12:00:00Z"));

        when(repository.existsById(eventId)).thenReturn(true);

        assertThat(service.accept(event)).isFalse();
    }

    @Test
    void ignoresNonNotifiableEvent() {
        SagaEvent event = new SagaEvent(UUID.randomUUID(), "LEG_HELD", UUID.randomUUID(),
                "voyageur-42", null, null, null, null,
                Instant.parse("2026-11-23T12:00:00Z"));

        assertThat(service.accept(event)).isFalse();
    }
}
