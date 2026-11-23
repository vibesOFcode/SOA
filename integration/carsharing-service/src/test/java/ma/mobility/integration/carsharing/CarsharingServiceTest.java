package ma.mobility.integration.carsharing;

import ma.mobility.integration.canonical.Holds.CancelStatus;
import ma.mobility.integration.canonical.Holds.HoldRequest;
import ma.mobility.integration.canonical.Holds.HoldResponse;
import ma.mobility.integration.canonical.Offer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CarsharingServiceTest {

    private MutableClock clock;
    private CarsharingService service;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-11-15T12:00:00Z"));
        service = new CarsharingService(clock, Duration.ofMinutes(10));
    }

    @Test
    void searchFiltersByRouteAndDateAndReflectsHeldCars() {
        HoldResponse hold = service.hold(new HoldRequest("CARSHARING:CAR-ORY-001", 2), null);

        List<Offer> offers = service.search("paris-orly", "Paris", LocalDate.of(2026, 11, 15));

        assertThat(offers).hasSize(1);
        assertThat(offers.get(0).seatsAvailable()).isEqualTo(3);
        assertThat(service.cancel(hold.holdId()).status()).isEqualTo(CancelStatus.HOLD_RELEASED);
        assertThat(service.search("Paris-Orly", "Paris", LocalDate.of(2026, 11, 15)).get(0).seatsAvailable())
                .isEqualTo(5);
    }

    @Test
    void holdIsIdempotentAndRejectsReuseWithDifferentRequest() {
        HoldRequest request = new HoldRequest("CAR-ORY-001", 2);

        HoldResponse first = service.hold(request, "booking-1:1");
        HoldResponse replay = service.hold(request, "booking-1:1");

        assertThat(replay.holdId()).isEqualTo(first.holdId());
        assertThat(service.search(null, null, null))
                .filteredOn(offer -> offer.offerId().equals("CARSHARING:CAR-ORY-001"))
                .singleElement()
                .extracting(Offer::seatsAvailable)
                .isEqualTo(3);
        assertThatThrownBy(() -> service.hold(new HoldRequest("CAR-ORY-001", 1), "booking-1:1"))
                .isInstanceOf(CarsharingService.IdempotencyConflictException.class);
    }

    @Test
    void confirmationAndCancellationAreIdempotentAndRestoreCapacityOnce() {
        HoldResponse hold = service.hold(new HoldRequest("CAR-ORY-001", 2), null);

        var confirmed = service.confirm(hold.holdId());

        assertThat(service.confirm(hold.holdId()).bookingRef()).isEqualTo(confirmed.bookingRef());
        assertThat(service.cancel(confirmed.bookingRef()).status()).isEqualTo(CancelStatus.BOOKING_CANCELLED);
        assertThat(service.cancel(confirmed.bookingRef()).status()).isEqualTo(CancelStatus.NOTHING_TO_CANCEL);
        assertThat(service.search(null, null, null))
                .filteredOn(offer -> offer.offerId().equals("CARSHARING:CAR-ORY-001"))
                .singleElement()
                .extracting(Offer::seatsAvailable)
                .isEqualTo(5);
    }

    @Test
    void expiredHoldRestoresCapacityAndCannotBeConfirmed() {
        HoldResponse hold = service.hold(new HoldRequest("CAR-ORY-001", 2), null);
        clock.advance(Duration.ofMinutes(10));

        assertThat(service.search(null, null, null))
                .filteredOn(offer -> offer.offerId().equals("CARSHARING:CAR-ORY-001"))
                .singleElement()
                .extracting(Offer::seatsAvailable)
                .isEqualTo(5);
        assertThatThrownBy(() -> service.confirm(hold.holdId()))
                .isInstanceOf(CarsharingService.NotAvailableException.class)
                .hasMessageContaining("expiré");
    }

    @Test
    void unknownOfferAndInsufficientCapacityAreBusinessErrors() {
        assertThatThrownBy(() -> service.hold(new HoldRequest("AIR:UNKNOWN", 1), null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.hold(new HoldRequest("CAR-ORY-001", 6), null))
                .isInstanceOf(CarsharingService.NotAvailableException.class);
        assertThatThrownBy(() -> service.hold(new HoldRequest("CAR-UNKNOWN", 1), null))
                .isInstanceOf(CarsharingService.NotAvailableException.class);
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        private MutableClock(Instant now) {
            this.now = now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }

        private void advance(Duration duration) {
            now = now.plus(duration);
        }
    }
}
