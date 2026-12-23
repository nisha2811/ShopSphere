package com.shopsphere.payment;

import com.shopsphere.exception.ApiException;
import com.shopsphere.order.OrderItem;
import com.shopsphere.order.OrderItemRepository;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;

@Service
public class InventoryReservationService {
    private final JdbcTemplate jdbc;
    private final OrderItemRepository items;
    public InventoryReservationService(JdbcTemplate jdbc, OrderItemRepository items) { this.jdbc = jdbc; this.items = items; }

    @Transactional
    public void reserve(UUID orderId, Instant expiresAt) {
        for (OrderItem item : items.findByOrderId(orderId).stream().sorted(java.util.Comparator.comparing(i -> i.getProduct().getId())).toList()) {
            int changed = jdbc.update("UPDATE products SET reserved_quantity = reserved_quantity + ?, version = version + 1 WHERE id = ? AND active = true AND stock_quantity - reserved_quantity >= ?",
                    item.getQuantity(), item.getProduct().getId(), item.getQuantity());
            if (changed != 1) throw new ApiException("Insufficient available stock for " + item.getProduct().getName(), HttpStatus.CONFLICT);
            jdbc.update("INSERT INTO inventory_reservations(id, order_id, product_id, quantity, status, expires_at) VALUES (?, ?, ?, ?, 'ACTIVE', ?)",
                    UUID.randomUUID(), orderId, item.getProduct().getId(), item.getQuantity(), java.sql.Timestamp.from(expiresAt));
        }
    }

    @Transactional
    public void decrementAvailableStock(UUID orderId) {
        for (OrderItem item : items.findByOrderId(orderId).stream().sorted(java.util.Comparator.comparing(i -> i.getProduct().getId())).toList()) {
            int changed = jdbc.update("UPDATE products SET stock_quantity = stock_quantity - ?, version = version + 1 WHERE id = ? AND active = true AND stock_quantity - reserved_quantity >= ?",
                    item.getQuantity(), item.getProduct().getId(), item.getQuantity());
            if (changed != 1) throw new ApiException("Insufficient available stock for " + item.getProduct().getName(), HttpStatus.CONFLICT);
        }
    }

    @Transactional
    public void consume(UUID orderId) {
        Integer activeCount = jdbc.queryForObject("SELECT COUNT(*) FROM inventory_reservations WHERE order_id=? AND status='ACTIVE'", Integer.class, orderId);
        int expectedCount = items.findByOrderId(orderId).size();
        if (activeCount == null || activeCount != expectedCount || expectedCount == 0)
            throw new ApiException("Inventory reservation expired or is incomplete; payment requires manual refund review", HttpStatus.CONFLICT);
        java.util.List<java.util.Map<String,Object>> active = jdbc.queryForList(
                "SELECT product_id, quantity FROM inventory_reservations WHERE order_id = ? AND status = 'ACTIVE' ORDER BY product_id FOR UPDATE", orderId);
        for (java.util.Map<String,Object> reservation : active) {
            UUID productId = reservation.get("product_id") instanceof UUID value ? value : UUID.fromString(String.valueOf(reservation.get("product_id")));
            int qty = ((Number) reservation.get("quantity")).intValue();
            int updated = jdbc.update("UPDATE products SET stock_quantity = stock_quantity - ?, reserved_quantity = GREATEST(0, reserved_quantity - ?), version = version + 1 WHERE id = ? AND stock_quantity >= ? AND reserved_quantity >= ?", qty, qty, productId, qty, qty);
            if (updated != 1) throw new ApiException("Reserved inventory could not be committed", HttpStatus.CONFLICT);
        }
        jdbc.update("UPDATE inventory_reservations SET status='CONSUMED', released_at=now() WHERE order_id=? AND status='ACTIVE'", orderId);
    }

    @Transactional
    public void release(UUID orderId) {
        java.util.List<java.util.Map<String,Object>> active = jdbc.queryForList(
                "SELECT product_id, quantity FROM inventory_reservations WHERE order_id = ? AND status = 'ACTIVE' ORDER BY product_id FOR UPDATE", orderId);
        for (java.util.Map<String,Object> reservation : active) {
            UUID productId = reservation.get("product_id") instanceof UUID value ? value : UUID.fromString(String.valueOf(reservation.get("product_id")));
            int qty = ((Number) reservation.get("quantity")).intValue();
            jdbc.update("UPDATE products SET reserved_quantity = GREATEST(0, reserved_quantity - ?), version = version + 1 WHERE id = ?", qty, productId);
        }
        jdbc.update("UPDATE inventory_reservations SET status='RELEASED', released_at=now() WHERE order_id=? AND status='ACTIVE'", orderId);
    }
}
