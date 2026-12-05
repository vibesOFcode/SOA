package ma.mobility.integration.bridge.air;

import ma.mobility.integration.bridge.core.NotAvailableException;
import ma.mobility.integration.bridge.core.OperatorUnavailableException;
import ma.mobility.integration.canonical.Holds.CancelStatus;
import ma.mobility.integration.canonical.Money;
import ma.mobility.integration.canonical.Offer;
import ma.mobility.integration.canonical.TransportMode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ws.client.core.WebServiceTemplate;
import org.springframework.ws.test.client.MockWebServiceServer;
import org.springframework.xml.transform.StringSource;

import java.io.IOException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.ws.test.client.RequestMatchers.payload;
import static org.springframework.ws.test.client.ResponseCreators.withException;
import static org.springframework.ws.test.client.ResponseCreators.withPayload;
import static org.springframework.ws.test.client.ResponseCreators.withServerOrReceiverFault;

/**
 * Vérifie la traduction XML <-> canonique sur de VRAIS messages SOAP
 * (sérialisés par JAXB selon le XSD fourni), sans serveur.
 */
class AirSoapAdapterTest {

    private static final String NS = "xmlns=\"http://mobility.ma/air\"";

    private MockWebServiceServer server;
    private AirSoapAdapter adapter;

    @BeforeEach
    void setUp() {
        AirSoapConfiguration config = new AirSoapConfiguration();
        AirProperties props = new AirProperties("http://air.test/ws", Duration.ofSeconds(1), Duration.ofSeconds(1));
        WebServiceTemplate template = config.airWebServiceTemplate(marshaller(config), props);
        server = MockWebServiceServer.createServer(template);
        adapter = new AirSoapAdapter(template);
    }

    private static org.springframework.oxm.jaxb.Jaxb2Marshaller marshaller(AirSoapConfiguration config) {
        var m = config.airMarshaller();
        try {
            m.afterPropertiesSet();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return m;
    }

    @Test
    void searchEnvoieLeBonMessageEtTraduitLesVols() {
        server.expect(payload(new StringSource(
                        "<searchFlightsRequest " + NS + "><origin>Rabat</origin><destination>Paris</destination>"
                                + "<date>2026-11-15</date></searchFlightsRequest>")))
                .andRespond(withPayload(new StringSource(
                        "<searchFlightsResponse " + NS + "><flight><flightId>AIR-RBA-ORY-1200</flightId>"
                                + "<origin>Rabat</origin><destination>Paris</destination>"
                                + "<departure>2026-11-15T12:00:00</departure><arrival>2026-11-15T15:10:00</arrival>"
                                + "<priceMinor>180000</priceMinor><seatsAvailable>40</seatsAvailable></flight>"
                                + "</searchFlightsResponse>")));

        List<Offer> offers = adapter.search("Rabat", "Paris", LocalDate.of(2026, 11, 15));

        assertThat(offers).singleElement().satisfies(o -> {
            assertThat(o.offerId()).isEqualTo("AIR:AIR-RBA-ORY-1200");
            assertThat(o.mode()).isEqualTo(TransportMode.AIR);
            assertThat(o.departure()).isEqualTo(LocalDateTime.of(2026, 11, 15, 12, 0));
            assertThat(o.unitPrice()).isEqualTo(Money.mad(180000));
            assertThat(o.seatsAvailable()).isEqualTo(40);
        });
        server.verify();
    }

    @Test
    void holdEtConfirm() {
        server.expect(payload(new StringSource(
                        "<holdFlightRequest " + NS + "><flightId>AIR-RBA-ORY-1200</flightId><seats>2</seats></holdFlightRequest>")))
                .andRespond(withPayload(new StringSource(
                        "<holdFlightResponse " + NS + "><holdId>HOLD-AIR-1</holdId></holdFlightResponse>")));
        server.expect(payload(new StringSource(
                        "<confirmFlightRequest " + NS + "><holdId>HOLD-AIR-1</holdId></confirmFlightRequest>")))
                .andRespond(withPayload(new StringSource(
                        "<confirmFlightResponse " + NS + "><bookingRef>BK-AIR-1</bookingRef></confirmFlightResponse>")));

        assertThat(adapter.hold("AIR-RBA-ORY-1200", 2)).isEqualTo("HOLD-AIR-1");
        assertThat(adapter.confirm("HOLD-AIR-1")).isEqualTo("BK-AIR-1");
        server.verify();
    }

    @Test
    void laSoapFaultServerDevientUneErreurMetier() {
        server.expect(payload(new StringSource(
                        "<holdFlightRequest " + NS + "><flightId>AIR-CMN-MAD-1800</flightId><seats>4</seats></holdFlightRequest>")))
                .andRespond(withServerOrReceiverFault("Plus assez de places sur AIR-CMN-MAD-1800", null));

        assertThatThrownBy(() -> adapter.hold("AIR-CMN-MAD-1800", 4))
                .isInstanceOf(NotAvailableException.class)
                .hasMessageContaining("Plus assez de places");
    }

    @Test
    void unePanneReseauDevientUneErreurTechnique() {
        server.expect(payload(new StringSource(
                        "<cancelFlightRequest " + NS + "><reference>BK-AIR-1</reference></cancelFlightRequest>")))
                .andRespond(withException(new IOException("Connection refused")));

        assertThatThrownBy(() -> adapter.cancel("BK-AIR-1"))
                .isInstanceOf(OperatorUnavailableException.class);
    }

    @Test
    void lesStatutsDAnnulationSontNormalises() {
        assertThat(AirSoapAdapter.toCancelStatus("HOLD_RELEASED")).isEqualTo(CancelStatus.HOLD_RELEASED);
        assertThat(AirSoapAdapter.toCancelStatus("BOOKING_CANCELLED")).isEqualTo(CancelStatus.BOOKING_CANCELLED);
        assertThat(AirSoapAdapter.toCancelStatus("NOT_FOUND")).isEqualTo(CancelStatus.NOTHING_TO_CANCEL);
        assertThat(AirSoapAdapter.toCancelStatus("???")).isEqualTo(CancelStatus.ACKNOWLEDGED);
    }
}
