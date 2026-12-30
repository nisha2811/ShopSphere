package com.shopsphere.notification;

import com.shopsphere.order.Order;
import com.shopsphere.product.Product;
import com.shopsphere.user.User;
import com.shopsphere.user.UserRepository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Persistent, per-user in-app notifications. Email delivery remains handled by EmailNotificationOutbox. */
@Service
public class InAppNotificationService {
    private final JdbcTemplate jdbc;
    private final UserRepository users;

    public InAppNotificationService(JdbcTemplate jdbc, UserRepository users) {
        this.jdbc = jdbc;
        this.users = users;
    }

    @Transactional
    public void notifyAdmins(String eventKey, String type, String title, String message, String link) {
        for (User admin : users.findAllByRoleAndActiveTrue("ADMIN")) {
            create(admin.getId(), eventKey, type, title, message, link);
        }
    }

    @Transactional
    public void customerRegistered(User customer) {
        notifyAdmins("customer-registered:" + customer.getId(), "CUSTOMER_REGISTERED",
                "New customer registered", customer.getFirstName() + " " + customer.getLastName()
                        + " created a ShopSphere account.", "/admin/customers");
    }

    @Transactional
    public void productCreated(Product product) {
        notifyAdmins("product-created:" + product.getId(), "PRODUCT_CREATED", "New product added",
                product.getName() + " was added to the shop.", "/admin");
        for (User customer : users.findAllByRoleAndActiveTrue("CUSTOMER")) {
            if (customer.isEmailVerified()) {
                create(customer.getId(), "new-product:" + product.getId(), "NEW_PRODUCT",
                        "New in ShopSphere", product.getName() + " is now available in the shop.",
                        "/products/" + product.getId());
            }
        }
    }

    @Transactional
    public void orderPlaced(Order order) {
        String shortId = shortId(order.getId());
        notifyAdmins("order-placed-admin:" + order.getId(), "ORDER_PLACED", "New order received",
                "Order " + shortId + " was placed by " + order.getUser().getFirstName() + ".", "/admin/orders");
        create(order.getUser().getId(), "order-placed-customer:" + order.getId(), "ORDER_PLACED",
                "Order received", "Your ShopSphere order " + shortId + " has been received.",
                "/orders/" + order.getId());
    }

    @Transactional
    public void orderStatusChanged(Order order) {
        String status = order.getStatus().name().replace('_', ' ').toLowerCase();
        create(order.getUser().getId(), "order-status:" + order.getId() + ":" + order.getStatus(),
                "ORDER_STATUS", "Order status updated", "Your order " + shortId(order.getId())
                        + " is now " + status + ".", "/orders/" + order.getId());
    }

    private void create(UUID userId, String eventKey, String type, String title, String message, String link) {
        jdbc.update("""
                INSERT INTO in_app_notifications
                    (id, user_id, event_key, type, title, message, target_url, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (user_id, event_key) DO NOTHING
                """, UUID.randomUUID(), userId, eventKey, type, title, message, link, Timestamp.from(Instant.now()));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> list(String email, int requestedLimit) {
        User user = users.findByEmailIgnoreCase(email).orElseThrow();
        int limit = Math.max(1, Math.min(requestedLimit, 30));
        List<Map<String, Object>> items = jdbc.queryForList("""
                SELECT id, type, title, message, target_url AS \"targetUrl\", read_at AS \"readAt\", created_at AS \"createdAt\"
                FROM in_app_notifications
                WHERE user_id = ?
                ORDER BY created_at DESC
                LIMIT ?
                """, user.getId(), limit);
        long unread = unreadCount(user.getId());
        Map<String, Object> byType = new LinkedHashMap<>();
        jdbc.queryForList("""
                SELECT type, COUNT(*) AS total
                FROM in_app_notifications
                WHERE user_id = ? AND read_at IS NULL
                GROUP BY type
                """, user.getId()).forEach(row -> byType.put((String) row.get("type"), ((Number) row.get("total")).longValue()));
        return Map.of("items", items, "unreadCount", unread, "unreadByType", byType);
    }

    @Transactional(readOnly = true)
    public long unreadCount(String email) {
        User user = users.findByEmailIgnoreCase(email).orElseThrow();
        return unreadCount(user.getId());
    }

    private long unreadCount(UUID userId) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM in_app_notifications WHERE user_id = ? AND read_at IS NULL",
                Long.class, userId);
        return count == null ? 0 : count;
    }

    @Transactional
    public void markRead(String email, UUID notificationId) {
        User user = users.findByEmailIgnoreCase(email).orElseThrow();
        jdbc.update("UPDATE in_app_notifications SET read_at = now() WHERE id = ? AND user_id = ? AND read_at IS NULL",
                notificationId, user.getId());
    }

    @Transactional
    public void markAllRead(String email) {
        User user = users.findByEmailIgnoreCase(email).orElseThrow();
        jdbc.update("UPDATE in_app_notifications SET read_at = now() WHERE user_id = ? AND read_at IS NULL", user.getId());
    }

    private String shortId(UUID id) {
        return "#" + id.toString().substring(0, 8).toUpperCase();
    }
}
