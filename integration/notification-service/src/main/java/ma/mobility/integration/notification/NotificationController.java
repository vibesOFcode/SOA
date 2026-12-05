package ma.mobility.integration.notification;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {
    private final NotificationService notifications;

    public NotificationController(NotificationService notifications) {
        this.notifications = notifications;
    }

    @GetMapping
    public List<NotificationEntity> all() {
        return notifications.findAll();
    }

    @GetMapping("/travellers/{travellerId}")
    public List<NotificationEntity> forTraveller(@PathVariable String travellerId) {
        return notifications.findByTraveller(travellerId);
    }
}
