package ma.mobility.integration.bridge.air;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.oxm.jaxb.Jaxb2Marshaller;
import org.springframework.ws.client.core.WebServiceTemplate;
import org.springframework.ws.transport.http.HttpUrlConnectionMessageSender;

@Configuration(proxyBeanMethods = false)
public class AirSoapConfiguration {

    /** Package des classes JAXB générées depuis air.xsd. */
    static final String JAXB_PACKAGE = "ma.mobility.integration.bridge.air.soap";

    @Bean
    Jaxb2Marshaller airMarshaller() {
        Jaxb2Marshaller marshaller = new Jaxb2Marshaller();
        marshaller.setContextPath(JAXB_PACKAGE);
        return marshaller;
    }

    @Bean
    WebServiceTemplate airWebServiceTemplate(Jaxb2Marshaller airMarshaller, AirProperties properties) {
        HttpUrlConnectionMessageSender sender = new HttpUrlConnectionMessageSender();
        sender.setConnectionTimeout(properties.connectTimeout());
        sender.setReadTimeout(properties.readTimeout());

        WebServiceTemplate template = new WebServiceTemplate(airMarshaller);
        template.setDefaultUri(properties.endpoint());
        template.setMessageSender(sender);
        return template;
    }
}
