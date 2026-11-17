package ma.mobility.integration.saga.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import ma.mobility.integration.canonical.TransportMode;

import java.time.Instant;

/** Une étape de la saga = une ressource réservée chez UN opérateur. */
@Entity
@Table(name = "booking_leg")
public class BookingLeg {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "booking_id")
    private TripBooking booking;

    @Column(nullable = false)
    private int seq;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TransportMode mode;

    @Column(nullable = false, length = 200)
    private String offerId;

    @Column(nullable = false)
    private int seats;

    @Column(length = 200)
    private String holdId;

    @Column(length = 200)
    private String bookingRef;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private LegStatus status = LegStatus.PENDING;

    @Column(length = 1000)
    private String lastError;

    /** Instant de la tentative de hold : sert à estimer l'expiration d'un maintien incertain. */
    private Instant holdAttemptedAt;

    protected BookingLeg() {
    }

    public BookingLeg(int seq, TransportMode mode, String offerId, int seats) {
        this.seq = seq;
        this.mode = mode;
        this.offerId = offerId;
        this.seats = seats;
    }

    void attachTo(TripBooking booking) {
        this.booking = booking;
    }

    public Long getId() { return id; }
    public int getSeq() { return seq; }
    public TransportMode getMode() { return mode; }
    public String getOfferId() { return offerId; }
    public int getSeats() { return seats; }
    public String getHoldId() { return holdId; }
    public void setHoldId(String holdId) { this.holdId = holdId; }
    public String getBookingRef() { return bookingRef; }
    public void setBookingRef(String bookingRef) { this.bookingRef = bookingRef; }
    public LegStatus getStatus() { return status; }
    public void setStatus(LegStatus status) { this.status = status; }
    public String getLastError() { return lastError; }
    public void setLastError(String lastError) {
        this.lastError = lastError == null || lastError.length() <= 1000 ? lastError : lastError.substring(0, 1000);
    }
    public Instant getHoldAttemptedAt() { return holdAttemptedAt; }
    public void setHoldAttemptedAt(Instant holdAttemptedAt) { this.holdAttemptedAt = holdAttemptedAt; }
}
