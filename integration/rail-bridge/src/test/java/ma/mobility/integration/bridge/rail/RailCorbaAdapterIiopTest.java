package ma.mobility.integration.bridge.rail;

import ma.mobility.integration.bridge.core.NotAvailableException;
import ma.mobility.integration.bridge.core.OperatorUnavailableException;
import ma.mobility.integration.canonical.Holds.CancelStatus;
import ma.mobility.integration.canonical.Money;
import ma.mobility.integration.canonical.Offer;
import ma.mobility.integration.canonical.TransportMode;
import mobility.rail.NotAvailable;
import mobility.rail.RailBookingPOA;
import mobility.rail.Trip;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.omg.CORBA.ORB;
import org.omg.PortableServer.POA;
import org.omg.PortableServer.POAHelper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Test d'intégration IIOP réel : un servant de test (squelette POA généré depuis
 * l'IDL FOURNI) tourne dans un ORB JacORB local, et le bridge s'y connecte via
 * un fichier IOR — exactement comme en production avec le serveur legacy.
 */
class RailCorbaAdapterIiopTest {

    @TempDir
    Path tmp;

    private final List<ORB> serverOrbs = new ArrayList<>();
    private RailBookingClient client;

    /** Servant minimal reproduisant le contrat documenté (pas l'implémentation legacy). */
    static class FakeRail extends RailBookingPOA {
        final AtomicInteger holds = new AtomicInteger();
        final List<String> cancelled = new ArrayList<>();
        int seats = 2;

        @Override
        public Trip[] search(String origin, String destination, String date) {
            return new Trip[]{
                    new Trip("RAIL-CAS-RAB-0730", "Casablanca", "Rabat",
                            "2026-11-15T07:30:00", "2026-11-15T08:25:00", 8000, seats),
                    new Trip("BROKEN", "X", "Y", "pas-une-date", "", 1, 1)};
        }

        @Override
        public String hold(String tripId, int n) throws NotAvailable {
            if (n > seats) throw new NotAvailable("Plus assez de places sur " + tripId);
            seats -= n;
            return "HOLD-RAIL-" + holds.incrementAndGet();
        }

        @Override
        public String confirm(String holdId) throws NotAvailable {
            if (!holdId.startsWith("HOLD-RAIL-")) throw new NotAvailable("Maintien inconnu ou expiré : " + holdId);
            return "BK-" + holdId;
        }

        @Override
        public void cancel(String ref) {
            cancelled.add(ref);
        }
    }

    private Path startServer(FakeRail servant) throws Exception {
        Properties props = new Properties();
        props.setProperty("org.omg.CORBA.ORBClass", "org.jacorb.orb.ORB");
        props.setProperty("org.omg.CORBA.ORBSingletonClass", "org.jacorb.orb.ORBSingleton");
        props.setProperty("OAIAddr", "127.0.0.1");
        ORB orb = ORB.init(new String[0], props);
        POA root = POAHelper.narrow(orb.resolve_initial_references("RootPOA"));
        root.the_POAManager().activate();
        String ior = orb.object_to_string(root.servant_to_reference(servant));
        Thread t = new Thread(orb::run, "test-rail-orb");
        t.setDaemon(true);
        t.start();
        serverOrbs.add(orb);
        Path file = tmp.resolve("RailBooking.ior");
        Files.writeString(file, ior);
        return file;
    }

    private RailCorbaAdapter adapterFor(Path iorFile) {
        client = new RailBookingClient(new RailProperties(iorFile.toString(), null,
                Duration.ofSeconds(3), Duration.ofSeconds(2)));
        return new RailCorbaAdapter(client);
    }

    @AfterEach
    void tearDown() {
        if (client != null) client.shutdown();
        serverOrbs.forEach(o -> o.shutdown(false));
    }

    @Test
    void searchTraduitLesTripsEnOffresCanoniques() throws Exception {
        RailCorbaAdapter adapter = adapterFor(startServer(new FakeRail()));

        List<Offer> offers = adapter.search("Casablanca", "Rabat", LocalDate.of(2026, 11, 15));

        // le trajet non conforme est écarté, pas propagé
        assertThat(offers).singleElement().satisfies(o -> {
            assertThat(o.offerId()).isEqualTo("RAIL:RAIL-CAS-RAB-0730");
            assertThat(o.mode()).isEqualTo(TransportMode.RAIL);
            assertThat(o.departure()).isEqualTo(LocalDateTime.of(2026, 11, 15, 7, 30));
            assertThat(o.unitPrice()).isEqualTo(Money.mad(8000));
            assertThat(o.seatsAvailable()).isEqualTo(2);
        });
    }

    @Test
    void cycleHoldConfirmCancel() throws Exception {
        FakeRail rail = new FakeRail();
        RailCorbaAdapter adapter = adapterFor(startServer(rail));

        String holdId = adapter.hold("RAIL-CAS-RAB-0730", 1);
        String bookingRef = adapter.confirm(holdId);
        CancelStatus status = adapter.cancel(bookingRef);

        assertThat(holdId).isEqualTo("HOLD-RAIL-1");
        assertThat(bookingRef).isEqualTo("BK-HOLD-RAIL-1");
        assertThat(status).isEqualTo(CancelStatus.ACKNOWLEDGED);
        assertThat(rail.cancelled).containsExactly("BK-HOLD-RAIL-1");
    }

    @Test
    void lExceptionIdlNotAvailableDevientUneErreurMetier() throws Exception {
        RailCorbaAdapter adapter = adapterFor(startServer(new FakeRail()));

        assertThatThrownBy(() -> adapter.hold("RAIL-CAS-RAB-0730", 5))
                .isInstanceOf(NotAvailableException.class)
                .hasMessageContaining("Plus assez de places");
    }

    @Test
    void serveurAbsentDonneUneErreurTechnique() {
        RailCorbaAdapter adapter = adapterFor(tmp.resolve("absent.ior"));

        assertThatThrownBy(() -> adapter.search(null, null, null))
                .isInstanceOf(OperatorUnavailableException.class);
    }

    @Test
    void seReconnecteQuandLeServeurRedemarreAvecUnNouvelIor() throws Exception {
        Path iorFile = startServer(new FakeRail());
        RailCorbaAdapter adapter = adapterFor(iorFile);
        assertThat(adapter.search(null, null, null)).hasSize(1);
        String firstIor = client.currentIor();

        // "redémarrage" : l'ancien ORB s'arrête, un nouveau publie un autre IOR au même endroit
        serverOrbs.remove(0).shutdown(true);
        startServer(new FakeRail());

        assertThat(adapter.search(null, null, null)).hasSize(1);
        assertThat(client.currentIor()).isNotEqualTo(firstIor);
    }
}
