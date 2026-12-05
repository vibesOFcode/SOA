package ma.mobility.integration.bridge.air;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/** Bridge SOAP (XML) -> REST canonique pour le partenaire aérien. */
@SpringBootApplication(scanBasePackages = "ma.mobility.integration.bridge")
@ConfigurationPropertiesScan
public class AirBridgeApplication {

    public static void main(String[] args) {
        SpringApplication.run(AirBridgeApplication.class, args);
    }
}
