package ma.mobility.integration.saga.events;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.concurrent.TimeUnit;

/**
 * Relais outbox -> Kafka. Désactivable ({@code integration.events.publisher.enabled=false})
 * pour les tests ou un déploiement sans broker : les événements restent alors en base.
 */
@Component
@ConditionalOnProperty(prefix = "integration.events.publisher", name = "enabled", havingValue = "true", matchIfMissing = true)
public class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);

    private final OutboxRepository outbox;
    private final KafkaTemplate<String, String> kafka;
    private final String topic;
    private final Clock clock;

    public OutboxPublisher(OutboxRepository outbox, KafkaTemplate<String, String> kafka,
                           @Value("${integration.events.topic}") String topic, Clock clock) {
        this.outbox = outbox;
        this.kafka = kafka;
        this.topic = topic;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${integration.events.publisher.interval:1000}")
    @Transactional
    public void publishPending() {
        for (OutboxEvent event : outbox.findTop100ByPublishedAtIsNullOrderByCreatedAtAsc()) {
            try {
                ProducerRecord<String, String> record =
                        new ProducerRecord<>(topic, event.getAggregateId().toString(), event.getPayload());
                record.headers().add("eventType", event.getType().getBytes(StandardCharsets.UTF_8));
                record.headers().add("eventId", event.getId().toString().getBytes(StandardCharsets.UTF_8));
                if (event.getOriginTraceId() != null) {
                    record.headers().add("originTraceId", event.getOriginTraceId().getBytes(StandardCharsets.UTF_8));
                }
                kafka.send(record).get(5, TimeUnit.SECONDS);
                event.markPublished(clock.instant());
            } catch (Exception e) {
                if (e instanceof InterruptedException) Thread.currentThread().interrupt();
                // On s'arrête pour préserver l'ordre ; nouvelle tentative au prochain cycle.
                log.warn("Publication Kafka impossible ({}), {} restera en attente", e.getMessage(), event.getId());
                return;
            }
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = "integration.events.publisher", name = "enabled", havingValue = "true", matchIfMissing = true)
    static class TopicConfig {
        @Bean
        NewTopic sagaEventsTopic(@Value("${integration.events.topic}") String topic) {
            return TopicBuilder.name(topic).partitions(3).replicas(1).build();
        }
    }
}
