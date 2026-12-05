package ma.mobility.integration.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Component
public class OrchestratorClient {
    private final RestClient restClient;
    private final RestClient notificationClient;

    public OrchestratorClient(RestClient.Builder builder,
                              @Value("${integration.orchestrator.url:http://localhost:8090}") String baseUrl,
                              @Value("${integration.notification-service.url:http://localhost:8095}") String notificationUrl) {
        this.restClient = builder.baseUrl(baseUrl).build();
        this.notificationClient = builder.clone().baseUrl(notificationUrl).build();
    }

    public ResponseEntity<JsonNode> search(String origin, String destination, LocalDate date, List<String> modes) {
        return restClient.get()
                .uri(uriBuilder -> {
                    uriBuilder.path("/api/v1/offers");
                    if (origin != null && !origin.isBlank()) uriBuilder.queryParam("origin", origin);
                    if (destination != null && !destination.isBlank()) uriBuilder.queryParam("destination", destination);
                    if (date != null) uriBuilder.queryParam("date", date);
                    if (modes != null && !modes.isEmpty()) uriBuilder.queryParam("modes", modes);
                    return uriBuilder.build();
                })
                .retrieve()
                .onStatus(status -> true, (request, response) -> {})
                .toEntity(JsonNode.class);
    }

    public ResponseEntity<JsonNode> book(Object body, String idempotencyKey) {
        RestClient.RequestBodySpec request = restClient.post().uri("/api/v1/trip-bookings");
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            request = request.header("Idempotency-Key", idempotencyKey);
        }
        return request.body(body).retrieve()
                .onStatus(status -> true, (restRequest, response) -> {})
                .toEntity(JsonNode.class);
    }

    public ResponseEntity<JsonNode> getBooking(UUID id) {
        return get("/api/v1/trip-bookings/" + id);
    }

    public ResponseEntity<JsonNode> cancel(UUID id) {
        return restClient.post()
                .uri("/api/v1/trip-bookings/" + id + "/cancellation")
                .retrieve()
                .onStatus(status -> true, (request, response) -> {})
                .toEntity(JsonNode.class);
    }

    private ResponseEntity<JsonNode> get(String path) {
        return restClient.get()
                .uri(path)
                .retrieve()
                .onStatus(status -> true, (request, response) -> {})
                .toEntity(JsonNode.class);
    }

    public ResponseEntity<JsonNode> notifications() {
        return notificationClient.get()
                .uri("/api/v1/notifications")
                .retrieve()
                .onStatus(status -> true, (request, response) -> {})
                .toEntity(JsonNode.class);
    }

    public ResponseEntity<JsonNode> notificationsForTraveller(String travellerId) {
        return notificationClient.get()
                .uri("/api/v1/notifications/travellers/" + travellerId)
                .retrieve()
                .onStatus(status -> true, (request, response) -> {})
                .toEntity(JsonNode.class);
    }
}
