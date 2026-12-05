package ma.mobility.integration.notification;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface NotificationRepository extends JpaRepository<NotificationEntity, UUID> {
    List<NotificationEntity> findByTravellerIdOrderByOccurredAtDesc(String travellerId);
    List<NotificationEntity> findAllByOrderByOccurredAtDesc();
}
