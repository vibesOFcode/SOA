package ma.mobility.integration.notification;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "notification", indexes = {
        @Index(name = "idx_notification_traveller", columnList = "travellerId, occurredAt"),
        @Index(name = "idx_notification_booking", columnList = "bookingId")
})
public class NotificationEntity {
    @Id
    private UUID eventId;

    @Column(nullable = false)
    private String type;

    @Column(nullable = false)
    private UUID bookingId;

    private String travellerId;

    @Column(length = 2000)
    private String message;

    @Column(nullable = false)
    private Instant occurredAt;

    @Column(nullable = false)
    private Instant receivedAt;

    protected NotificationEntity() {}

    public NotificationEntity(UUID eventId, String type, UUID bookingId, String travellerId,
                              String message, Instant occurredAt, Instant receivedAt) {
        this.eventId = eventId;
        this.type = type;
        this.bookingId = bookingId;
        this.travellerId = travellerId;
        this.message = message;
        this.occurredAt = occurredAt;
        this.receivedAt = receivedAt;
    }

    public UUID getEventId() { return eventId; }
    public String getType() { return type; }
    public UUID getBookingId() { return bookingId; }
    public String getTravellerId() { return travellerId; }
    public String getMessage() { return message; }
    public Instant getOccurredAt() { return occurredAt; }
    public Instant getReceivedAt() { return receivedAt; }
}
