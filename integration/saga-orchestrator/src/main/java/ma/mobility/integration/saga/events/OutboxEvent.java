package ma.mobility.integration.saga.events;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Outbox transactionnelle : l'événement est écrit dans la MÊME transaction que
 * l'état de la saga, puis publié sur Kafka par {@link OutboxPublisher}.
 * Pas de « double écriture » base + broker : un événement ne peut être ni perdu
 * (crash entre les deux) ni publié pour un état non commité.
 * Livraison « au moins une fois » : les consommateurs dédupliquent sur {@code eventId}.
 */
@Entity
@Table(name = "outbox_event", indexes = @Index(name = "idx_outbox_pending", columnList = "publishedAt, createdAt"))
public class OutboxEvent {

    @Id
    private UUID id;

    @Column(nullable = false)
    private UUID aggregateId;

    @Column(nullable = false, length = 50)
    private String type;

    @Column(nullable = false, length = 8000)
    private String payload;

    @Column(nullable = false)
    private Instant createdAt;

    private Instant publishedAt;

    /** Trace de la requête qui a produit l'événement (l'outbox est asynchrone : sans cela, la corrélation est perdue). */
    @Column(length = 64)
    private String originTraceId;

    protected OutboxEvent() {
    }

    public OutboxEvent(UUID id, UUID aggregateId, String type, String payload, Instant createdAt, String originTraceId) {
        this.originTraceId = originTraceId;
        this.id = id;
        this.aggregateId = aggregateId;
        this.type = type;
        this.payload = payload;
        this.createdAt = createdAt;
    }

    public void markPublished(Instant at) {
        this.publishedAt = at;
    }

    public UUID getId() { return id; }
    public UUID getAggregateId() { return aggregateId; }
    public String getType() { return type; }
    public String getPayload() { return payload; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getPublishedAt() { return publishedAt; }
    public String getOriginTraceId() { return originTraceId; }
}
