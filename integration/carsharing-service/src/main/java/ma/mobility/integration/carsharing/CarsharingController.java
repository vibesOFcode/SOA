package ma.mobility.integration.carsharing;

import ma.mobility.integration.canonical.ErrorCodes;
import ma.mobility.integration.canonical.Holds.CancelResponse;
import ma.mobility.integration.canonical.Holds.ConfirmResponse;
import ma.mobility.integration.canonical.Holds.HoldRequest;
import ma.mobility.integration.canonical.Holds.HoldResponse;
import ma.mobility.integration.canonical.Offer;
import ma.mobility.integration.canonical.TransportMode;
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

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
public class CarsharingController {

    private final CarsharingService service;

    public CarsharingController(CarsharingService service) {
        this.service = service;
    }

    @GetMapping("/operator")
    public Map<String, Object> describe() {
        return Map.of(
                "mode", TransportMode.CARSHARING,
                "operator", CarsharingService.OPERATOR,
                "holdTtlSeconds", service.holdTtl().toSeconds());
    }

    @GetMapping("/offers")
    public List<Offer> search(@RequestParam(required = false) String origin,
                              @RequestParam(required = false) String destination,
                              @RequestParam(required = false)
                              @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return service.search(origin, destination, date);
    }

    @PostMapping("/holds")
    public ResponseEntity<HoldResponse> hold(
            @RequestBody HoldRequest request,
            @RequestHeader(name = ErrorCodes.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.hold(request, idempotencyKey));
    }

    @PostMapping("/holds/{holdId}/confirmation")
    public ConfirmResponse confirm(@PathVariable String holdId) {
        return service.confirm(holdId);
    }

    @DeleteMapping("/bookings/{reference}")
    public CancelResponse cancel(@PathVariable String reference) {
        return service.cancel(reference);
    }
}
