package ma.mobility.integration.notification;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;

@Service
public class NotificationService {
    private final NotificationRepository repository;
    private final Clock clock;

    public NotificationService(NotificationRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional
    public boolean accept(SagaEvent event) {
        if (!isNotifiable(event.type())) return false;
        if (repository.existsById(event.eventId())) return false;

        NotificationEntity notification = new NotificationEntity(
                event.eventId(),
                event.type(),
                event.bookingId(),
                event.travellerId(),
                message(event),
                event.occurredAt(),
                clock.instant());
        try {
            repository.saveAndFlush(notification);
            return true;
        } catch (DataIntegrityViolationException duplicate) {
            return false;
        }
    }

    public List<NotificationEntity> findAll() {
        return repository.findAllByOrderByOccurredAtDesc();
    }

    public List<NotificationEntity> findByTraveller(String travellerId) {
        return repository.findByTravellerIdOrderByOccurredAtDesc(travellerId);
    }

    static boolean isNotifiable(String type) {
        return "SAGA_CONFIRMED".equals(type)
                || "SAGA_COMPENSATED".equals(type)
                || "TRIP_CANCELLED".equals(type);
    }

    private String message(SagaEvent event) {
        return switch (event.type()) {
            case "SAGA_CONFIRMED" -> "Votre voyage a ete confirme.";
            case "SAGA_COMPENSATED" -> "Votre reservation a echoue et les maintiens ont ete compenses.";
            case "TRIP_CANCELLED" -> "Votre voyage a ete annule.";
            default -> "Evenement de voyage.";
        };
    }
}
