package ma.mobility.integration.saga.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TripBookingRepository extends JpaRepository<TripBooking, UUID> {

    Optional<TripBooking> findByIdempotencyKey(String idempotencyKey);

    /** Sagas non terminées et inactives depuis {@code before} : à reprendre (panne, redémarrage). */
    List<TripBooking> findTop50ByStatusInAndUpdatedAtBeforeOrderByUpdatedAtAsc(Collection<SagaStatus> statuses,
                                                                               Instant before);
}
