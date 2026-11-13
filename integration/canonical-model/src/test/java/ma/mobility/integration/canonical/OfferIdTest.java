package ma.mobility.integration.canonical;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OfferIdTest {

    @Test
    void parseEtToStringSontSymetriques() {
        OfferId id = OfferId.parse("RAIL:RAIL-CAS-RAB-0730");
        assertThat(id.mode()).isEqualTo(TransportMode.RAIL);
        assertThat(id.operatorRef()).isEqualTo("RAIL-CAS-RAB-0730");
        assertThat(id.toString()).isEqualTo("RAIL:RAIL-CAS-RAB-0730");
    }

    @Test
    void leModeEstInsensibleALaCasse() {
        assertThat(OfferId.parse("air:AIR-RBA-ORY-1200").mode()).isEqualTo(TransportMode.AIR);
    }

    @Test
    void refuseLesFormatsInvalides() {
        assertThatThrownBy(() -> OfferId.parse("RAIL-CAS-RAB-0730")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> OfferId.parse("BUS:X")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> OfferId.parse("RAIL:")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void leBridgeAccepteLIdentifiantBrutOuCanonique() {
        assertThat(OfferId.operatorRefFor("RAIL:T1", TransportMode.RAIL)).isEqualTo("T1");
        assertThat(OfferId.operatorRefFor("T1", TransportMode.RAIL)).isEqualTo("T1");
        assertThatThrownBy(() -> OfferId.operatorRefFor("AIR:F1", TransportMode.RAIL))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void moneyAdditionneDansLaMemeDevise() {
        assertThat(Money.mad(8000).plus(Money.mad(180000))).isEqualTo(Money.mad(188000));
        assertThat(Money.mad(8000).times(2)).isEqualTo(Money.mad(16000));
        assertThatThrownBy(() -> Money.mad(1).plus(new Money(1, "EUR"))).isInstanceOf(IllegalArgumentException.class);
    }
}
