package ma.mobility.integration.bridge.air;

import ma.mobility.integration.bridge.air.soap.CancelFlightRequest;
import ma.mobility.integration.bridge.air.soap.CancelFlightResponse;
import ma.mobility.integration.bridge.air.soap.ConfirmFlightRequest;
import ma.mobility.integration.bridge.air.soap.ConfirmFlightResponse;
import ma.mobility.integration.bridge.air.soap.Flight;
import ma.mobility.integration.bridge.air.soap.HoldFlightRequest;
import ma.mobility.integration.bridge.air.soap.HoldFlightResponse;
import ma.mobility.integration.bridge.air.soap.SearchFlightsRequest;
import ma.mobility.integration.bridge.air.soap.SearchFlightsResponse;
import ma.mobility.integration.bridge.core.NotAvailableException;
import ma.mobility.integration.bridge.core.OperatorAdapter;
import ma.mobility.integration.bridge.core.OperatorUnavailableException;
import ma.mobility.integration.canonical.Holds.CancelStatus;
import ma.mobility.integration.canonical.Money;
import ma.mobility.integration.canonical.Offer;
import ma.mobility.integration.canonical.OfferId;
import ma.mobility.integration.canonical.TransportMode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.ws.client.WebServiceClientException;
import org.springframework.ws.client.WebServiceIOException;
import org.springframework.ws.client.core.WebServiceTemplate;
import org.springframework.ws.soap.client.SoapFaultClientException;

import javax.xml.namespace.QName;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Adaptateur SOAP : traduit les messages {@code http://mobility.ma/air} vers le contrat canonique.
 * C'est la couche anti-corruption — aucun type JAXB n'en sort.
 *
 * <p>Erreurs : le partenaire signale l'indisponibilité par une SOAP Fault de code
 * {@code Server} (voir WSDL, fault {@code NotAvailable}) -> erreur métier. Une panne
 * réseau, un délai dépassé ou une réponse HTTP inattendue -> erreur technique.</p>
 */
@Component
public class AirSoapAdapter implements OperatorAdapter {

    private static final Logger log = LoggerFactory.getLogger(AirSoapAdapter.class);
    static final String OPERATOR = "air-partner";

    private final WebServiceTemplate soap;

    public AirSoapAdapter(WebServiceTemplate airWebServiceTemplate) {
        this.soap = airWebServiceTemplate;
    }

    @Override
    public TransportMode mode() {
        return TransportMode.AIR;
    }

    @Override
    public String operatorName() {
        return OPERATOR;
    }

    @Override
    public List<Offer> search(String origin, String destination, LocalDate date) {
        SearchFlightsRequest request = new SearchFlightsRequest();
        request.setOrigin(nullToEmpty(origin));
        request.setDestination(nullToEmpty(destination));
        request.setDate(date == null ? "" : date.toString());

        SearchFlightsResponse response = send("searchFlights", request);
        List<Offer> offers = new ArrayList<>();
        for (Flight flight : response.getFlight()) {
            Offer offer = toOffer(flight);
            if (offer != null) {
                offers.add(offer);
            }
        }
        return offers;
    }

    @Override
    public String hold(String flightId, int seats) {
        HoldFlightRequest request = new HoldFlightRequest();
        request.setFlightId(flightId);
        request.setSeats(seats);
        HoldFlightResponse response = send("holdFlight", request);
        return response.getHoldId();
    }

    @Override
    public String confirm(String holdId) {
        ConfirmFlightRequest request = new ConfirmFlightRequest();
        request.setHoldId(holdId);
        ConfirmFlightResponse response = send("confirmFlight", request);
        return response.getBookingRef();
    }

    @Override
    public CancelStatus cancel(String reference) {
        CancelFlightRequest request = new CancelFlightRequest();
        request.setReference(reference);
        CancelFlightResponse response = send("cancelFlight", request);
        return toCancelStatus(response.getStatus());
    }

    /** Mapping XSD -> canonique. Package-private pour les tests. */
    static Offer toOffer(Flight f) {
        try {
            return new Offer(
                    OfferId.of(TransportMode.AIR, f.getFlightId()).toString(),
                    TransportMode.AIR,
                    OPERATOR,
                    f.getOrigin(),
                    f.getDestination(),
                    LocalDateTime.parse(f.getDeparture()),
                    LocalDateTime.parse(f.getArrival()),
                    Money.mad(f.getPriceMinor()),
                    f.getSeatsAvailable());
        } catch (DateTimeParseException | IllegalArgumentException | NullPointerException e) {
            log.warn("Vol {} ignoré : données non conformes au contrat ({})", f.getFlightId(), e.getMessage());
            return null;
        }
    }

    /** Statuts textuels du partenaire -> énumération canonique. */
    static CancelStatus toCancelStatus(String status) {
        if (status == null) {
            return CancelStatus.ACKNOWLEDGED;
        }
        return switch (status) {
            case "HOLD_RELEASED" -> CancelStatus.HOLD_RELEASED;
            case "BOOKING_CANCELLED" -> CancelStatus.BOOKING_CANCELLED;
            case "NOT_FOUND", "IGNORED" -> CancelStatus.NOTHING_TO_CANCEL;
            default -> CancelStatus.ACKNOWLEDGED;
        };
    }

    @SuppressWarnings("unchecked")
    private <T> T send(String operation, Object request) {
        return translate(operation, () -> (T) soap.marshalSendAndReceive(request));
    }

    private <T> T translate(String operation, Supplier<T> call) {
        try {
            T response = call.get();
            if (response == null) {
                throw new OperatorUnavailableException("Réponse SOAP vide pour " + operation);
            }
            return response;
        } catch (SoapFaultClientException fault) {
            QName code = fault.getFaultCode();
            if (code != null && "Server".equals(code.getLocalPart())) {
                // fault NotAvailable du WSDL : refus métier
                throw new NotAvailableException(fault.getFaultStringOrReason());
            }
            throw new OperatorUnavailableException(
                    "SOAP Fault inattendue sur " + operation + " (" + code + ") : " + fault.getFaultStringOrReason(), fault);
        } catch (WebServiceIOException e) {
            throw new OperatorUnavailableException("Partenaire aérien injoignable (" + operation + ")", e);
        } catch (WebServiceClientException e) {
            throw new OperatorUnavailableException("Erreur SOAP sur " + operation + " : " + e.getMessage(), e);
        }
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s.trim();
    }
}
