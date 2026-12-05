package ma.mobility.integration.saga.api;

import ma.mobility.integration.canonical.TransportMode;
import ma.mobility.integration.saga.search.OfferSearchService;
import ma.mobility.integration.saga.search.OfferSearchService.SearchResult;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

@RestController
@RequestMapping("/api/v1/offers")
public class OfferSearchController {

    private final OfferSearchService search;

    public OfferSearchController(OfferSearchService search) {
        this.search = search;
    }

    /**
     * {@code GET /api/v1/offers?origin=Casablanca&destination=Rabat&date=2026-11-15&modes=RAIL,AIR}
     */
    @GetMapping
    public SearchResult search(@RequestParam(required = false) String origin,
                               @RequestParam(required = false) String destination,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                               @RequestParam(required = false) List<String> modes) {
        List<TransportMode> selected = modes == null || modes.isEmpty()
                ? Arrays.asList(TransportMode.values())
                : modes.stream().map(TransportMode::parse).toList();
        return search.search(origin, destination, date, selected);
    }
}
