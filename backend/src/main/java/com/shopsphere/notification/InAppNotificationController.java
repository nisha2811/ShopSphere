package com.shopsphere.notification;

import java.util.Map;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/notifications")
public class InAppNotificationController {
    private final InAppNotificationService notifications;

    public InAppNotificationController(InAppNotificationService notifications) {
        this.notifications = notifications;
    }

    @GetMapping
    public Map<String, Object> list(Authentication authentication,
            @RequestParam(defaultValue = "12") int limit) {
        return notifications.list(authentication.getName(), limit);
    }

    @GetMapping("/unread-count")
    public Map<String, Long> unreadCount(Authentication authentication) {
        return Map.of("unreadCount", notifications.unreadCount(authentication.getName()));
    }

    @PatchMapping("/{id}/read")
    public void markRead(Authentication authentication, @PathVariable UUID id) {
        notifications.markRead(authentication.getName(), id);
    }

    @PostMapping("/read-all")
    public void markAllRead(Authentication authentication) {
        notifications.markAllRead(authentication.getName());
    }
}
