package ma.mobility.integration.saga.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Dossier de voyage = instance de saga (journal persistant de son avancement). */
@Entity
@Table(name = "trip_booking")
public class TripBooking {

    @Id
    private UUID id;

    /** Clé d'idempotence fournie par le client (en-tête Idempotency-Key). */
    @Column(unique = true, length = 200)
    private String idempotencyKey;

    /** Empreinte de la requête : même clé + contenu différent = erreur du client. */
    @Column(nullable = false, length = 2000)
    private String requestFingerprint;

    @Column(length = 100)
    private String travellerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SagaStatus status;

    @Column(length = 1000)
    private String failureReason;

    /** Date limite de confirmation (1er maintien + durée de vie - marge de sécurité). */
    private Instant confirmDeadline;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    @OneToMany(mappedBy = "booking", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @OrderBy("seq ASC")
    private List<BookingLeg> legs = new ArrayList<>();

    protected TripBooking() {
    }

    public TripBooking(UUID id, String idempotencyKey, String requestFingerprint, String travellerId, Instant now) {
        this.id = id;
        this.idempotencyKey = idempotencyKey;
        this.requestFingerprint = requestFingerprint;
        this.travellerId = travellerId;
        this.status = SagaStatus.STARTED;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void addLeg(BookingLeg leg) {
        leg.attachTo(this);
        legs.add(leg);
    }

    public BookingLeg leg(int seq) {
        return legs.stream().filter(l -> l.getSeq() == seq).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Étape inconnue : " + seq));
    }

    public void transition(SagaStatus next, Instant now) {
        this.status = next;
        this.updatedAt = now;
    }

    public void touch(Instant now) {
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getRequestFingerprint() { return requestFingerprint; }
    public String getTravellerId() { return travellerId; }
    public SagaStatus getStatus() { return status; }
    public String getFailureReason() { return failureReason; }
    public void setFailureReason(String failureReason) {
        this.failureReason = failureReason == null || failureReason.length() <= 1000
                ? failureReason : failureReason.substring(0, 1000);
    }
    public Instant getConfirmDeadline() { return confirmDeadline; }
    public void setConfirmDeadline(Instant confirmDeadline) { this.confirmDeadline = confirmDeadline; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public List<BookingLeg> getLegs() { return legs; }
}
