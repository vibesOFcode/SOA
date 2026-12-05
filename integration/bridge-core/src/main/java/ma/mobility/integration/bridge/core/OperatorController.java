package ma.mobility.integration.bridge.core;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import ma.mobility.integration.canonical.ErrorCodes;
import ma.mobility.integration.canonical.Holds.CancelResponse;
import ma.mobility.integration.canonical.Holds.CancelStatus;
import ma.mobility.integration.canonical.Holds.ConfirmResponse;
import ma.mobility.integration.canonical.Holds.HoldRequest;
import ma.mobility.integration.canonical.Holds.HoldResponse;
import ma.mobility.integration.canonical.Offer;
import ma.mobility.integration.canonical.OfferId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * API REST canonique d'un opérateur (voir {@code contracts/operator-api.yaml}).
 * Identique pour le rail (CORBA), l'aérien (SOAP) et l'autopartage (REST natif) :
 * la saga n'a qu'un seul client à écrire.
 */
@RestController
@RequestMapping("/api/v1")
public class OperatorController {

    private static final Logger log = LoggerFactory.getLogger(OperatorController.class);

    private final OperatorAdapter adapter;
    private final IdempotencyStore idempotency;
    private final ObservationRegistry observations;
    private final Clock clock;

    public OperatorController(OperatorAdapter adapter, IdempotencyStore idempotency,
                              ObservationRegistry observations, Clock clock) {
        this.adapter = adapter;
        this.idempotency = idempotency;
        this.observations = observations;
        this.clock = clock;
    }

    @GetMapping("/operator")
    public Map<String, Object> describe() {
        return Map.of(
                "mode", adapter.mode(),
                "operator", adapter.operatorName(),
                "holdTtlSeconds", adapter.holdTtl().toSeconds());
    }

    @GetMapping("/offers")
    public List<Offer> search(@RequestParam(required = false) String origin,
                              @RequestParam(required = false) String destination,
                              @RequestParam(required = false)
                              @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return observe("search", () -> adapter.search(origin, destination, date));
    }

    /**
     * Maintien. Sans {@code Idempotency-Key}, chaque appel crée un nouveau maintien
     * (comportement legacy) ; avec, un rejeu renvoie le même holdId.
     */
    @PostMapping("/holds")
    public ResponseEntity<HoldResponse> hold(@RequestBody HoldRequest request,
                                             @RequestHeader(name = ErrorCodes.IDEMPOTENCY_KEY_HEADER, required = false)
                                             String idempotencyKey) {
        if (request == null || request.seats() <= 0) {
            throw new IllegalArgumentException("Le nombre de places doit être strictement positif");
        }
        String operatorRef = OfferId.operatorRefFor(request.offerId(), adapter.mode());
        String key = "hold:" + (idempotencyKey == null || idempotencyKey.isBlank()
                ? UUID.randomUUID() : idempotencyKey);
        String fingerprint = operatorRef + "#" + request.seats();

        String holdId = idempotency.execute(key, fingerprint,
                () -> observe("hold", () -> adapter.hold(operatorRef, request.seats())));

        log.info("hold {} x{} -> {}", operatorRef, request.seats(), holdId);
        HoldResponse body = new HoldResponse(holdId, OfferId.of(adapter.mode(), operatorRef).toString(),
                adapter.mode(), request.seats(), clock.instant().plus(adapter.holdTtl()));
        return ResponseEntity.status(HttpStatus.CREATED).body(body);
    }

    /** Confirmation, rendue idempotente par holdId (le legacy refuse un 2e confirm). */
    @PostMapping("/holds/{holdId}/confirmation")
    public ConfirmResponse confirm(@PathVariable String holdId) {
        String bookingRef = idempotency.execute("confirm:" + holdId, holdId,
                () -> observe("confirm", () -> adapter.confirm(holdId)));
        log.info("confirm {} -> {}", holdId, bookingRef);
        return new ConfirmResponse(holdId, bookingRef, adapter.mode());
    }

    /** Compensation : accepte un holdId OU un bookingRef ; toujours 200 (idempotent). */
    @DeleteMapping("/bookings/{reference}")
    public CancelResponse cancel(@PathVariable String reference) {
        CancelStatus status = observe("cancel", () -> adapter.cancel(reference));
        log.info("cancel {} -> {}", reference, status);
        return new CancelResponse(reference, adapter.mode(), status);
    }

    /** Un span par appel legacy : rend visible, dans la trace, le passage IIOP/SOAP. */
    private <T> T observe(String operation, Supplier<T> call) {
        return Observation.createNotStarted("legacy.call", observations)
                .contextualName(adapter.mode().name().toLowerCase() + " " + operation)
                .lowCardinalityKeyValue("operator", adapter.operatorName())
                .lowCardinalityKeyValue("operation", operation)
                .observe(call);
    }
}
