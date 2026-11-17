package ma.mobility.integration.bridge.rail;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/** Bridge CORBA (IIOP) -> REST canonique pour l'opérateur ferroviaire. */
@SpringBootApplication(scanBasePackages = "ma.mobility.integration.bridge")
@ConfigurationPropertiesScan
public class RailBridgeApplication {

    public static void main(String[] args) {
        SpringApplication.run(RailBridgeApplication.class, args);
    }
}
