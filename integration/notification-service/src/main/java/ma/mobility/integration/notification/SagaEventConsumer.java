package ma.mobility.integration.notification;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class SagaEventConsumer {
    private static final Logger log = LoggerFactory.getLogger(SagaEventConsumer.class);
    private final ObjectMapper json;
    private final NotificationService notifications;

    public SagaEventConsumer(ObjectMapper json, NotificationService notifications) {
        this.json = json;
        this.notifications = notifications;
    }

    @KafkaListener(topics = "${integration.events.topic:mobility.saga.events}")
    public void onMessage(String payload) {
        try {
            SagaEvent event = json.readValue(payload, SagaEvent.class);
            boolean stored = notifications.accept(event);
            if (stored) {
                log.info("Notification persisted eventId={} type={} bookingId={}",
                        event.eventId(), event.type(), event.bookingId());
            }
        } catch (Exception e) {
            throw new IllegalStateException("Cannot consume saga event: " + e.getMessage(), e);
        }
    }
}
