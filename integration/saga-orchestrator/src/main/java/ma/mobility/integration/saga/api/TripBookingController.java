package ma.mobility.integration.saga.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import ma.mobility.integration.canonical.ErrorCodes;
import ma.mobility.integration.saga.domain.SagaStatus;
import ma.mobility.integration.saga.domain.TripBookingView;
import ma.mobility.integration.saga.orchestration.TripBookingSaga;
import ma.mobility.integration.saga.orchestration.TripBookingSaga.LegCommand;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Réservation multimodale. Codes de retour :
 * <ul>
 *   <li>201 — CONFIRMED : tout est réservé ;</li>
 *   <li>409 — COMPENSATED / COMPENSATING : une étape a échoué, les autres ont été (ou sont) annulées ;</li>
 *   <li>un rejeu avec la même {@code Idempotency-Key} renvoie le même dossier.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/trip-bookings")
public class TripBookingController {

    private final TripBookingSaga saga;

    public TripBookingController(TripBookingSaga saga) {
        this.saga = saga;
    }

    public record LegRequest(@NotBlank String offerId, @Min(1) @Max(9) int seats) {
    }

    public record BookingRequest(@Size(max = 100) String travellerId,
                                 @NotEmpty @Size(max = 5) List<@Valid LegRequest> legs) {
    }

    @PostMapping
    public ResponseEntity<TripBookingView> book(@Valid @RequestBody BookingRequest request,
                                                @RequestHeader(name = ErrorCodes.IDEMPOTENCY_KEY_HEADER, required = false)
                                                String idempotencyKey) {
        TripBookingView view = saga.book(request.travellerId(),
                request.legs().stream().map(l -> new LegCommand(l.offerId(), l.seats())).toList(),
                idempotencyKey == null || idempotencyKey.isBlank() ? null : idempotencyKey);
        return ResponseEntity.status(httpStatus(view.status())).body(view);
    }

    @GetMapping("/{id}")
    public TripBookingView get(@PathVariable UUID id) {
        return saga.get(id);
    }

    /** Annulation d'un voyage confirmé. Idempotente : la rejouer renvoie le même état. */
    @PostMapping("/{id}/cancellation")
    public TripBookingView cancel(@PathVariable UUID id) {
        return saga.cancel(id);
    }

    private static HttpStatus httpStatus(SagaStatus status) {
        return switch (status) {
            case CONFIRMED -> HttpStatus.CREATED;
            case COMPENSATED, COMPENSATING -> HttpStatus.CONFLICT;
            default -> HttpStatus.ACCEPTED;
        };
    }
}
