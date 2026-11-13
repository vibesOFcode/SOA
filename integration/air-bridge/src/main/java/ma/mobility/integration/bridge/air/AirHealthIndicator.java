package ma.mobility.integration.bridge.air;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** {@code /actuator/health} : le WSDL du partenaire est-il publié ? */
@Component("airSoap")
public class AirHealthIndicator implements HealthIndicator {

    private final AirProperties properties;
    private final HttpClient http;

    public AirHealthIndicator(AirProperties properties) {
        this.properties = properties;
        this.http = HttpClient.newBuilder().connectTimeout(properties.connectTimeout()).build();
    }

    @Override
    public Health health() {
        String wsdl = properties.endpoint().replaceAll("/+$", "") + "/air.wsdl";
        try {
            HttpResponse<Void> response = http.send(
                    HttpRequest.newBuilder(URI.create(wsdl)).timeout(Duration.ofSeconds(3)).GET().build(),
                    HttpResponse.BodyHandlers.discarding());
            return (response.statusCode() == 200 ? Health.up() : Health.down())
                    .withDetail("wsdl", wsdl).withDetail("status", response.statusCode()).build();
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return Health.down().withDetail("wsdl", wsdl).withException(e).build();
        }
    }
}
