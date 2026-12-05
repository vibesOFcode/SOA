package ma.mobility.integration.bridge.rail;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

/** {@code /actuator/health} : vérifie que l'objet CORBA distant répond réellement (IIOP). */
@Component("railCorba")
public class RailHealthIndicator implements HealthIndicator {

    private final RailBookingClient client;

    public RailHealthIndicator(RailBookingClient client) {
        this.client = client;
    }

    @Override
    public Health health() {
        return client.ping()
                ? Health.up().withDetail("protocol", "IIOP").build()
                : Health.down().withDetail("protocol", "IIOP").build();
    }
}
