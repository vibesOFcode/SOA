package ma.mobility.integration.bridge.rail;

import ma.mobility.integration.bridge.core.NotAvailableException;
import ma.mobility.integration.bridge.core.OperatorAdapter;
import ma.mobility.integration.canonical.Holds.CancelStatus;
import ma.mobility.integration.canonical.Money;
import ma.mobility.integration.canonical.Offer;
import ma.mobility.integration.canonical.OfferId;
import ma.mobility.integration.canonical.TransportMode;
import mobility.rail.NotAvailable;
import mobility.rail.Trip;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * Adaptateur CORBA : traduit {@code mobility::rail::RailBooking} vers le contrat canonique.
 * C'est la couche anti-corruption — aucun type {@code mobility.rail.*} n'en sort.
 */
@Component
public class RailCorbaAdapter implements OperatorAdapter {

    private static final Logger log = LoggerFactory.getLogger(RailCorbaAdapter.class);
    static final String OPERATOR = "rail-operator";

    private final RailBookingClient client;

    public RailCorbaAdapter(RailBookingClient client) {
        this.client = client;
    }

    @Override
    public TransportMode mode() {
        return TransportMode.RAIL;
    }

    @Override
    public String operatorName() {
        return OPERATOR;
    }

    @Override
    public List<Offer> search(String origin, String destination, LocalDate date) {
        // L'IDL n'a pas de type "optionnel" : chaîne vide = pas de filtre.
        Trip[] trips = call("search", true, rb -> rb.search(
                nullToEmpty(origin), nullToEmpty(destination), date == null ? "" : date.toString()));
        List<Offer> offers = new ArrayList<>(trips.length);
        for (Trip trip : trips) {
            Offer offer = toOffer(trip);
            if (offer != null) {
                offers.add(offer);
            }
        }
        return offers;
    }

    @Override
    public String hold(String tripId, int seats) {
        return call("hold", false, rb -> rb.hold(tripId, seats));
    }

    @Override
    public String confirm(String holdId) {
        return call("confirm", false, rb -> rb.confirm(holdId));
    }

    @Override
    public CancelStatus cancel(String reference) {
        call("cancel", true, rb -> {
            rb.cancel(reference);
            return null;
        });
        // IDL : void -> on sait seulement que l'opérateur a accusé réception.
        return CancelStatus.ACKNOWLEDGED;
    }

    /** Mapping IDL -> canonique. Package-private pour les tests. */
    static Offer toOffer(Trip t) {
        try {
            return new Offer(
                    OfferId.of(TransportMode.RAIL, t.tripId).toString(),
                    TransportMode.RAIL,
                    OPERATOR,
                    t.origin,
                    t.destination,
                    LocalDateTime.parse(t.departure),
                    LocalDateTime.parse(t.arrival),
                    Money.mad(t.priceMinor),
                    t.seatsAvailable);
        } catch (DateTimeParseException | IllegalArgumentException e) {
            log.warn("Trajet {} ignoré : données non conformes au contrat ({})", t.tripId, e.getMessage());
            return null;
        }
    }

    private <T> T call(String operation, boolean idempotent, RailBookingClient.CorbaCall<T> corbaCall) {
        try {
            return client.invoke(operation, idempotent, corbaCall);
        } catch (NotAvailable e) {
            throw new NotAvailableException(e.reason);
        }
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s.trim();
    }
}
