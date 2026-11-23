package ma.mobility.integration.carsharing;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;


@SpringBootApplication(scanBasePackages = {
        "ma.mobility.integration.bridge",
        "ma.mobility.integration.carsharing"
})
@ConfigurationPropertiesScan
@EnableScheduling
public class CarsharingOperatorApplication {

    public static void main(String[] args) {
        SpringApplication.run(CarsharingOperatorApplication.class, args);
    }
}
