package ma.mobility.integration.saga.operator;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import ma.mobility.integration.canonical.ErrorCodes;
import ma.mobility.integration.canonical.Holds.CancelResponse;
import ma.mobility.integration.canonical.Holds.ConfirmResponse;
import ma.mobility.integration.canonical.Holds.HoldRequest;
import ma.mobility.integration.canonical.Holds.HoldResponse;
import ma.mobility.integration.canonical.Offer;
import ma.mobility.integration.canonical.TransportMode;
import org.springframework.boot.web.client.ClientHttpRequestFactories;
import org.springframework.boot.web.client.ClientHttpRequestFactorySettings;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.LocalDate;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Implémentation REST du {@link OperatorClient}, décorée PAR OPÉRATEUR par :
 * <ul>
 *   <li>un <b>circuit breaker</b> (instances {@code rail}, {@code air}, {@code carsharing}) :
 *       un opérateur en panne n'entraîne pas les autres et n'épuise pas les threads ;</li>
 *   <li>un <b>retry</b> limité aux pannes techniques. Il est sûr pour TOUTES les
 *       opérations : search/cancel sont idempotents par nature, hold l'est via
 *       l'en-tête {@code Idempotency-Key}, confirm via le cache du bridge.</li>
 * </ul>
 * Le {@code RestClient.Builder} de Spring Boot propage l'en-tête W3C {@code traceparent}.
 */
@Component
public class RestOperatorClient implements OperatorClient {

    private static final ParameterizedTypeReference<List<Offer>> OFFERS = new ParameterizedTypeReference<>() {
    };

    private final OperatorProperties properties;
    private final Map<TransportMode, RestClient> clients = new EnumMap<>(TransportMode.class);
    private final CircuitBreakerRegistry circuitBreakers;
    private final RetryRegistry retries;

    public RestOperatorClient(OperatorProperties properties, RestClient.Builder builder,
                              CircuitBreakerRegistry circuitBreakers, RetryRegistry retries) {
        this.properties = properties;
        this.circuitBreakers = circuitBreakers;
        this.retries = retries;
        var requestFactory = ClientHttpRequestFactories.get(ClientHttpRequestFactorySettings.DEFAULTS
                .withConnectTimeout(properties.connectTimeout())
                .withReadTimeout(properties.readTimeout()));
        properties.operators().forEach((mode, baseUrl) -> clients.put(mode, builder.clone()
                .baseUrl(baseUrl + "/api/v1")
                .requestFactory(requestFactory)
                .defaultStatusHandler(HttpStatusCode::isError, (req, res) -> {
                    throw toException(mode, res.getStatusCode(), readProblem(res.getBody()));
                })
                .build()));
    }

    @Override
    public boolean isEnabled(TransportMode mode) {
        return clients.containsKey(mode);
    }

    @Override
    public List<Offer> search(TransportMode mode, String origin, String destination, LocalDate date) {
        return call(mode, () -> client(mode).get()
                .uri(b -> b.path("/offers")
                        .queryParamIfPresent("origin", java.util.Optional.ofNullable(origin))
                        .queryParamIfPresent("destination", java.util.Optional.ofNullable(destination))
                        .queryParamIfPresent("date", java.util.Optional.ofNullable(date))
                        .build())
                .retrieve()
                .body(OFFERS));
    }

    @Override
    public HoldResponse hold(TransportMode mode, String offerId, int seats, String idempotencyKey) {
        return call(mode, () -> client(mode).post()
                .uri("/holds")
                .header(ErrorCodes.IDEMPOTENCY_KEY_HEADER, idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new HoldRequest(offerId, seats))
                .retrieve()
                .body(HoldResponse.class));
    }

    @Override
    public ConfirmResponse confirm(TransportMode mode, String holdId) {
        return call(mode, () -> client(mode).post()
                .uri("/holds/{holdId}/confirmation", holdId)
                .retrieve()
                .body(ConfirmResponse.class));
    }

    @Override
    public CancelResponse cancel(TransportMode mode, String reference) {
        return call(mode, () -> client(mode).delete()
                .uri("/bookings/{reference}", reference)
                .retrieve()
                .body(CancelResponse.class));
    }

    private RestClient client(TransportMode mode) {
        RestClient client = clients.get(mode);
        if (client == null) {
            throw new OperatorBusinessException(mode, "Aucun opérateur déployé pour le mode " + mode);
        }
        return client;
    }

    private <T> T call(TransportMode mode, Supplier<T> remoteCall) {
        String name = mode.name().toLowerCase(Locale.ROOT);
        CircuitBreaker cb = circuitBreakers.circuitBreaker(name);
        Retry retry = retries.retry(name);
        Supplier<T> guarded = () -> {
            try {
                return remoteCall.get();
            } catch (ResourceAccessException e) {
                throw new OperatorTechnicalException(mode, "Opérateur " + mode + " injoignable : " + e.getMessage(), e);
            } catch (RestClientException e) {
                throw new OperatorTechnicalException(mode, "Réponse invalide de l'opérateur " + mode, e);
            }
        };
        try {
            return Retry.decorateSupplier(retry, CircuitBreaker.decorateSupplier(cb, guarded)).get();
        } catch (CallNotPermittedException e) {
            throw new OperatorTechnicalException(mode, "Circuit ouvert vers l'opérateur " + mode, e);
        }
    }

    private static RuntimeException toException(TransportMode mode, HttpStatusCode status, ProblemDetail problem) {
        String detail = problem != null && problem.getDetail() != null ? problem.getDetail() : "HTTP " + status.value();
        if (status.is4xxClientError()) {
            return new OperatorBusinessException(mode, detail);
        }
        return new OperatorTechnicalException(mode, "Opérateur " + mode + " en erreur : " + detail, null);
    }

    private static ProblemDetail readProblem(java.io.InputStream body) {
        try {
            byte[] bytes = body.readAllBytes();
            if (bytes.length == 0) return null;
            return JsonHolder.MAPPER.readValue(bytes, ProblemDetail.class);
        } catch (Exception e) {
            return null;
        }
    }

    private static final class JsonHolder {
        static final com.fasterxml.jackson.databind.ObjectMapper MAPPER = new com.fasterxml.jackson.databind.ObjectMapper()
                .configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    }
}
