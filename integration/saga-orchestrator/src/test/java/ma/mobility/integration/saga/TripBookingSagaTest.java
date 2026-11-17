package ma.mobility.integration.saga;

import ma.mobility.integration.canonical.Holds.CancelResponse;
import ma.mobility.integration.canonical.Holds.CancelStatus;
import ma.mobility.integration.canonical.Holds.ConfirmResponse;
import ma.mobility.integration.canonical.Holds.HoldResponse;
import ma.mobility.integration.canonical.TransportMode;
import ma.mobility.integration.saga.domain.LegStatus;
import ma.mobility.integration.saga.domain.SagaStatus;
import ma.mobility.integration.saga.domain.TripBookingView;
import ma.mobility.integration.saga.events.OutboxEvent;
import ma.mobility.integration.saga.events.OutboxRepository;
import ma.mobility.integration.saga.operator.OperatorBusinessException;
import ma.mobility.integration.saga.operator.OperatorClient;
import ma.mobility.integration.saga.operator.OperatorTechnicalException;
import ma.mobility.integration.saga.orchestration.TripBookingSaga;
import ma.mobility.integration.saga.orchestration.TripBookingSaga.LegCommand;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Scénarios de la saga, opérateurs simulés : nominal, échec au hold, échec au confirm,
 * issue incertaine, fenêtre expirée, panne pendant la compensation, idempotence.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:saga;DB_CLOSE_DELAY=-1",
        "integration.events.publisher.enabled=false",
        "integration.saga.recovery.enabled=false",
        "integration.operators.RAIL=http://rail.test",
        "integration.operators.AIR=http://air.test",
        "integration.operators.CARSHARING=http://car.test",
        "management.tracing.enabled=false",
        "spring.main.allow-bean-definition-overriding=true"
})
class TripBookingSagaTest {

    static final String TRAIN = "RAIL:RAIL-CAS-RAB-0730";
    static final String FLIGHT = "AIR:AIR-RBA-ORY-1200";
    static final String CAR = "CARSHARING:CAR-ORY-001";

    /** Horloge contrôlable pour simuler l'écoulement des 10 minutes de maintien. */
    static class MutableClock extends Clock {
        Instant now = Instant.parse("2026-11-15T06:00:00Z");
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return this; }
        /** Avance d'1 ms à chaque lecture : ordre des événements outbox déterministe. */
        public synchronized Instant instant() { now = now.plusMillis(1); return now; }
        void advance(Duration d) { now = now.plus(d); }
    }

    @TestConfiguration
    static class ClockConfig {
        @Bean
        @Primary
        MutableClock clock() {
            return new MutableClock();
        }
    }

    @MockBean
    OperatorClient operators;

    @Autowired
    TripBookingSaga saga;

    @Autowired
    OutboxRepository outbox;

    @Autowired
    MutableClock clock;

    @BeforeEach
    void setUp() {
        when(operators.isEnabled(any())).thenReturn(true);
        stubHold(TransportMode.RAIL, "H-RAIL");
        stubHold(TransportMode.AIR, "H-AIR");
        stubHold(TransportMode.CARSHARING, "H-CAR");
        stubConfirm(TransportMode.RAIL, "H-RAIL", "BK-RAIL");
        stubConfirm(TransportMode.AIR, "H-AIR", "BK-AIR");
        stubConfirm(TransportMode.CARSHARING, "H-CAR", "BK-CAR");
        when(operators.cancel(any(), anyString())).thenAnswer(inv ->
                new CancelResponse(inv.getArgument(1), inv.getArgument(0), CancelStatus.ACKNOWLEDGED));
    }

    private void stubHold(TransportMode mode, String holdId) {
        when(operators.hold(eq(mode), anyString(), anyInt(), anyString())).thenAnswer(inv ->
                new HoldResponse(holdId, inv.getArgument(1), mode, inv.getArgument(2), clock.instant().plusSeconds(600)));
    }

    private void stubConfirm(TransportMode mode, String holdId, String ref) {
        when(operators.confirm(mode, holdId)).thenReturn(new ConfirmResponse(holdId, ref, mode));
    }

    private static List<LegCommand> trainFlightCar() {
        return List.of(new LegCommand(TRAIN, 1), new LegCommand(FLIGHT, 1), new LegCommand(CAR, 1));
    }

    private List<String> eventTypes(TripBookingView view) {
        return outbox.findByAggregateIdOrderByCreatedAtAsc(view.id()).stream().map(OutboxEvent::getType).toList();
    }

    @Test
    void nominal_lesTroisEtapesSontConfirmees() {
        Instant start = clock.instant();
        TripBookingView view = saga.book("voyageur-1", trainFlightCar(), null);

        assertThat(view.status()).isEqualTo(SagaStatus.CONFIRMED);
        assertThat(view.legs()).extracting(TripBookingView.LegView::bookingRef)
                .containsExactly("BK-RAIL", "BK-AIR", "BK-CAR");
        assertThat(view.legs()).allMatch(l -> l.status() == LegStatus.CONFIRMED);
        // échéance = 1er hold + 10 min de maintien - 2 min de marge
        assertThat(view.confirmDeadline()).isBetween(start.plus(Duration.ofMinutes(8)),
                start.plus(Duration.ofMinutes(8)).plusSeconds(1));
        verify(operators, never()).cancel(any(), anyString());
        assertThat(eventTypes(view)).startsWith("SAGA_STARTED").endsWith("SAGA_CONFIRMED");
    }

    @Test
    void holdRefuse_lesMaintiensDejaObtenusSontLiberesEnOrdreInverse() {
        when(operators.hold(eq(TransportMode.CARSHARING), anyString(), anyInt(), anyString()))
                .thenThrow(new OperatorBusinessException(TransportMode.CARSHARING, "Plus de véhicule"));

        TripBookingView view = saga.book("v", trainFlightCar(), null);

        assertThat(view.status()).isEqualTo(SagaStatus.COMPENSATED);
        assertThat(view.failureReason()).contains("Plus de véhicule");
        assertThat(view.legs()).extracting(TripBookingView.LegView::status)
                .containsExactly(LegStatus.RELEASED, LegStatus.RELEASED, LegStatus.HOLD_REJECTED);
        InOrder order = inOrder(operators);
        order.verify(operators).cancel(TransportMode.AIR, "H-AIR");
        order.verify(operators).cancel(TransportMode.RAIL, "H-RAIL");
        verify(operators, never()).confirm(any(), anyString());
        assertThat(eventTypes(view)).contains("LEG_HOLD_FAILED", "SAGA_COMPENSATING").endsWith("SAGA_COMPENSATED");
    }

    @Test
    void volCompletAvantLeTrain_leTrainEstLibere() {
        // scénario de démo : AIR-CMN-MAD-1800 n'a que 3 places
        when(operators.hold(eq(TransportMode.AIR), anyString(), anyInt(), anyString()))
                .thenThrow(new OperatorBusinessException(TransportMode.AIR, "Plus assez de places sur AIR-CMN-MAD-1800"));

        TripBookingView view = saga.book("v", List.of(new LegCommand(TRAIN, 4),
                new LegCommand("AIR:AIR-CMN-MAD-1800", 4)), null);

        assertThat(view.status()).isEqualTo(SagaStatus.COMPENSATED);
        verify(operators).cancel(TransportMode.RAIL, "H-RAIL");
    }

    @Test
    void confirmRefuse_lesReservationsFermesSontAnnuleesEtLesMaintiensLiberes() {
        when(operators.confirm(TransportMode.AIR, "H-AIR"))
                .thenThrow(new OperatorBusinessException(TransportMode.AIR, "Maintien expiré"));

        TripBookingView view = saga.book("v", trainFlightCar(), null);

        assertThat(view.status()).isEqualTo(SagaStatus.COMPENSATED);
        assertThat(view.legs()).extracting(TripBookingView.LegView::status)
                .containsExactly(LegStatus.CANCELLED, LegStatus.RELEASED, LegStatus.RELEASED);
        verify(operators).cancel(TransportMode.RAIL, "BK-RAIL");   // réservation ferme
        verify(operators).cancel(TransportMode.AIR, "H-AIR");      // maintien (idempotent si déjà parti)
        verify(operators).cancel(TransportMode.CARSHARING, "H-CAR"); // maintien jamais confirmé
    }

    @Test
    void confirmIncertain_onRecupereLaReferenceViaLeBridgeIdempotentPuisOnAnnule() {
        when(operators.confirm(TransportMode.AIR, "H-AIR"))
                .thenThrow(new OperatorTechnicalException(TransportMode.AIR, "Read timed out", null))
                .thenReturn(new ConfirmResponse("H-AIR", "BK-AIR", TransportMode.AIR));

        TripBookingView view = saga.book("v", trainFlightCar(), null);

        assertThat(view.status()).isEqualTo(SagaStatus.COMPENSATED);
        assertThat(view.legs().get(1).status()).isEqualTo(LegStatus.CANCELLED);
        assertThat(view.legs().get(1).bookingRef()).isEqualTo("BK-AIR");
        verify(operators).cancel(TransportMode.AIR, "BK-AIR");
    }

    @Test
    void fenetreDeMaintienDepassee_onNeConfirmePasEtOnCompense() {
        when(operators.hold(eq(TransportMode.AIR), anyString(), anyInt(), anyString())).thenAnswer(inv -> {
            clock.advance(Duration.ofMinutes(9)); // opérateur très lent
            return new HoldResponse("H-AIR", inv.getArgument(1), TransportMode.AIR, 1, clock.instant());
        });

        TripBookingView view = saga.book("v", trainFlightCar(), null);

        assertThat(view.status()).isEqualTo(SagaStatus.COMPENSATED);
        assertThat(view.failureReason()).contains("Fenêtre de maintien dépassée");
        verify(operators, never()).confirm(any(), anyString());
    }

    @Test
    void panneDuranteLaCompensation_laSagaResteACompenserPuisAboutitAuRejeu() {
        when(operators.hold(eq(TransportMode.CARSHARING), anyString(), anyInt(), anyString()))
                .thenThrow(new OperatorBusinessException(TransportMode.CARSHARING, "Plus de véhicule"));
        when(operators.cancel(TransportMode.RAIL, "H-RAIL"))
                .thenThrow(new OperatorTechnicalException(TransportMode.RAIL, "COMM_FAILURE", null))
                .thenReturn(new CancelResponse("H-RAIL", TransportMode.RAIL, CancelStatus.ACKNOWLEDGED));

        TripBookingView first = saga.book("v", trainFlightCar(), null);
        assertThat(first.status()).isEqualTo(SagaStatus.COMPENSATING);
        assertThat(first.legs().get(0).status()).isEqualTo(LegStatus.HELD);

        // ce que fait SagaRecovery périodiquement : rejouer la compensation (cancel idempotent)
        TripBookingView second = saga.runCompensation(first.id());
        assertThat(second.status()).isEqualTo(SagaStatus.COMPENSATED);
        assertThat(second.legs()).extracting(TripBookingView.LegView::status)
                .containsExactly(LegStatus.RELEASED, LegStatus.RELEASED, LegStatus.HOLD_REJECTED);
        // l'aérien, déjà compensé, n'est pas rappelé
        verify(operators, times(1)).cancel(TransportMode.AIR, "H-AIR");
    }

    @Test
    void idempotence_unRejeuAvecLaMemeCleNeRelancePasLaSaga() {
        TripBookingView first = saga.book("v", trainFlightCar(), "client-key-1");
        TripBookingView replay = saga.book("v", trainFlightCar(), "client-key-1");

        assertThat(replay.id()).isEqualTo(first.id());
        assertThat(replay.status()).isEqualTo(SagaStatus.CONFIRMED);
        verify(operators, times(1)).hold(eq(TransportMode.RAIL), anyString(), anyInt(), anyString());
        assertThatThrownBy(() -> saga.book("v", List.of(new LegCommand(TRAIN, 2)), "client-key-1"))
                .isInstanceOf(TripBookingSaga.IdempotencyConflictException.class);
    }

    @Test
    void lesClesDeHoldSontDeterministesParEtape() {
        TripBookingView view = saga.book("v", trainFlightCar(), null);

        verify(operators).hold(TransportMode.RAIL, TRAIN, 1, view.id() + ":1");
        verify(operators).hold(TransportMode.AIR, FLIGHT, 1, view.id() + ":2");
    }

    @Test
    void annulationParLeVoyageurEstIdempotente() {
        TripBookingView booked = saga.book("v", trainFlightCar(), null);

        TripBookingView cancelled = saga.cancel(booked.id());
        TripBookingView again = saga.cancel(booked.id());

        assertThat(cancelled.status()).isEqualTo(SagaStatus.CANCELLED);
        assertThat(again.status()).isEqualTo(SagaStatus.CANCELLED);
        verify(operators, times(1)).cancel(TransportMode.RAIL, "BK-RAIL");
        assertThat(eventTypes(booked)).endsWith("TRIP_CANCELLED");
    }

    @Test
    void uneOffreMalFormeeEstRefuseeSansRienEngager() {
        assertThatThrownBy(() -> saga.book("v", List.of(new LegCommand("RAIL-SANS-PREFIXE", 1)), null))
                .isInstanceOf(IllegalArgumentException.class);
        verify(operators, never()).hold(any(), anyString(), anyInt(), anyString());
    }
}
