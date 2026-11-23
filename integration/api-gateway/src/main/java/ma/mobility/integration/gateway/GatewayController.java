package ma.mobility.integration.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class GatewayController {
    private final OrchestratorClient orchestrator;

    public GatewayController(OrchestratorClient orchestrator) {
        this.orchestrator = orchestrator;
    }

    public record LegRequest(@NotBlank String offerId, @Min(1) @Max(9) int seats) {}

    public record BookingRequest(@Size(max = 100) String travellerId,
                                 @NotEmpty @Size(max = 5) List<@Valid LegRequest> legs) {}

    @GetMapping("/offers")
    public ResponseEntity<JsonNode> search(
            @RequestParam(required = false) String origin,
            @RequestParam(required = false) String destination,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) List<String> modes) {
        return orchestrator.search(origin, destination, date, modes);
    }

    @PostMapping("/trip-bookings")
    public ResponseEntity<JsonNode> book(@Valid @RequestBody BookingRequest request,
                                         @RequestHeader(name = "Idempotency-Key", required = false)
                                         String idempotencyKey) {
        return orchestrator.book(request, idempotencyKey);
    }

    @GetMapping("/trip-bookings/{id}")
    public ResponseEntity<JsonNode> getBooking(@PathVariable UUID id) {
        return orchestrator.getBooking(id);
    }

    @PostMapping("/trip-bookings/{id}/cancellation")
    public ResponseEntity<JsonNode> cancel(@PathVariable UUID id) {
        return orchestrator.cancel(id);
    }

    @GetMapping("/notifications")
    public ResponseEntity<JsonNode> notifications() {
        return orchestrator.notifications();
    }

    @GetMapping("/notifications/travellers/{travellerId}")
    public ResponseEntity<JsonNode> notificationsForTraveller(@PathVariable String travellerId) {
        return orchestrator.notificationsForTraveller(travellerId);
    }
}
