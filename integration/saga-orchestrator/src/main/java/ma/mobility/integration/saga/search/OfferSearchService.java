package ma.mobility.integration.saga.search;

import io.micrometer.context.ContextExecutorService;
import io.micrometer.context.ContextSnapshotFactory;
import jakarta.annotation.PreDestroy;
import ma.mobility.integration.canonical.Offer;
import ma.mobility.integration.canonical.TransportMode;
import ma.mobility.integration.saga.operator.OperatorClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Recherche agrégée : interroge EN PARALLÈLE le rail (CORBA), l'aérien (SOAP) et
 * l'autopartage (REST), puis fusionne dans le modèle canonique.
 * Un opérateur en panne ne fait pas échouer la recherche : résultat partiel + avertissement.
 */
@Service
public class OfferSearchService {

    private static final Logger log = LoggerFactory.getLogger(OfferSearchService.class);

    private final OperatorClient operators;
    /** Le contexte de trace est propagé aux threads de l'exécuteur (un span par opérateur). */
    private final ExecutorService executor;
    private final ExecutorService rawExecutor;

    public OfferSearchService(OperatorClient operators) {
        this.operators = operators;
        this.rawExecutor = Executors.newFixedThreadPool(6);
        this.executor = ContextExecutorService.wrap(rawExecutor,
                () -> ContextSnapshotFactory.builder().build().captureAll());
    }

    public record SearchResult(List<Offer> offers, Map<TransportMode, String> unavailableOperators) {
    }

    public SearchResult search(String origin, String destination, LocalDate date, List<TransportMode> modes) {
        Map<TransportMode, CompletableFuture<List<Offer>>> calls = new EnumMap<>(TransportMode.class);
        for (TransportMode mode : modes) {
            if (operators.isEnabled(mode)) {
                calls.put(mode, CompletableFuture.supplyAsync(
                        () -> operators.search(mode, origin, destination, date), executor));
            }
        }

        List<Offer> offers = new ArrayList<>();
        Map<TransportMode, String> unavailable = new EnumMap<>(TransportMode.class);
        calls.forEach((mode, future) -> {
            try {
                offers.addAll(future.join());
            } catch (RuntimeException e) {
                Throwable cause = e.getCause() != null ? e.getCause() : e;
                log.warn("Recherche {} indisponible : {}", mode, cause.getMessage());
                unavailable.put(mode, cause.getMessage());
            }
        });
        offers.sort(Comparator.comparing(Offer::departure, Comparator.nullsLast(Comparator.naturalOrder())));
        return new SearchResult(offers, unavailable);
    }

    @PreDestroy
    void shutdown() {
        rawExecutor.shutdownNow();
    }
}
