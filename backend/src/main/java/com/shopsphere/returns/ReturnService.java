package com.shopsphere.returns;

import com.shopsphere.exception.ApiException;
import com.shopsphere.order.Order;
import com.shopsphere.order.OrderService;
import com.shopsphere.order.OrderStatus;
import com.shopsphere.notification.EmailNotificationOutbox;
import com.shopsphere.payment.Payment;
import com.shopsphere.payment.PaymentOperationsService;
import com.shopsphere.payment.PaymentRepository;
import com.shopsphere.payment.PaymentStatus;
import com.shopsphere.promotion.PromotionService;
import com.shopsphere.user.User;
import com.shopsphere.user.UserRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.sql.Timestamp;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReturnService {
    private static final long RETURN_WINDOW_DAYS = 5;

    private final JdbcTemplate jdbc;
    private final UserRepository users;
    private final OrderService orders;
    private final PaymentRepository payments;
    private final PaymentOperationsService paymentOperations;
    private final PromotionService promotions;
    private final EmailNotificationOutbox notifications;

    public ReturnService(JdbcTemplate jdbc, UserRepository users, OrderService orders,
            PaymentRepository payments, PaymentOperationsService paymentOperations, PromotionService promotions,
            EmailNotificationOutbox notifications) {
        this.jdbc = jdbc;
        this.users = users;
        this.orders = orders;
        this.payments = payments;
        this.paymentOperations = paymentOperations;
        this.promotions = promotions;
        this.notifications = notifications;
    }

    @Transactional
    public Map<String, Object> request(String email, UUID orderId, String reason, String note) {
        User user = users.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ApiException("User not found", HttpStatus.NOT_FOUND));
        Order order = orders.get(email, orderId);
        Instant deliveredAt = order.getDeliveredAt() == null ? order.getUpdatedAt() : order.getDeliveredAt();
        if (order.getStatus() != OrderStatus.DELIVERED || deliveredAt == null
                || Instant.now().isAfter(deliveredAt.plus(RETURN_WINDOW_DAYS, ChronoUnit.DAYS))) {
            throw new ApiException("Returns can only be requested within 5 days of delivery",
                    HttpStatus.CONFLICT);
        }

        UUID id = UUID.randomUUID();
        try {
            jdbc.update("""
                    INSERT INTO return_requests
                        (id, order_id, user_id, reason, customer_note, status, requested_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, 'PENDING', ?, ?)
                    """, id, orderId, user.getId(), reason.trim(),
                    note == null || note.isBlank() ? null : note.trim(),
                    now(), now());
        } catch (org.springframework.dao.DuplicateKeyException exception) {
            throw new ApiException("A return request already exists for this order", HttpStatus.CONFLICT);
        }
        notifications.returnRequested(user.getEmail(), orderId, id);
        return find(id);
    }

    public List<Map<String, Object>> mine(String email) {
        User user = users.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ApiException("User not found", HttpStatus.NOT_FOUND));
        return jdbc.queryForList("""
                SELECT r.id, r.order_id, r.reason, r.customer_note, r.admin_note,
                       r.status, r.refund_reference, r.requested_at, r.updated_at
                FROM return_requests r
                WHERE r.user_id = ?
                ORDER BY r.requested_at DESC
                """, user.getId());
    }

    public List<Map<String, Object>> all() {
        return jdbc.queryForList("""
                SELECT r.id, r.order_id, r.reason, r.customer_note, r.admin_note,
                       r.status, r.refund_reference, r.requested_at, r.updated_at,
                       u.email, u.first_name, u.last_name
                FROM return_requests r
                JOIN users u ON u.id = r.user_id
                ORDER BY r.requested_at DESC
                """);
    }

    @Transactional
    public Map<String, Object> decide(UUID requestId, String decision, String adminNote) {
        if (!"APPROVED".equals(decision) && !"REJECTED".equals(decision)) {
            throw new ApiException("Decision must be APPROVED or REJECTED", HttpStatus.BAD_REQUEST);
        }
        int updated = jdbc.update("""
                UPDATE return_requests
                SET status = ?, admin_note = ?, updated_at = ?
                WHERE id = ? AND status = 'PENDING'
                """, decision, adminNote == null || adminNote.isBlank() ? null : adminNote.trim(),
                now(), requestId);
        if (updated == 0) {
            if (!exists(requestId)) throw new ApiException("Return request not found", HttpStatus.NOT_FOUND);
            throw new ApiException("Return request has already been reviewed", HttpStatus.CONFLICT);
        }
        Map<String, Object> updatedRequest = find(requestId);
        UUID orderId = UUID.fromString(String.valueOf(updatedRequest.get("order_id")));
        String notificationStatus = "APPROVED".equals(decision) ? "RETURN_APPROVED" : "RETURN_REJECTED";
        notifications.refundUpdate(customerEmail(requestId), orderId,
                "return:" + requestId + ":decision:" + decision,
                notificationStatus, null,
                adminNote == null || adminNote.isBlank() ? null : adminNote.trim());
        return updatedRequest;
    }

    @Transactional
    public Map<String, Object> receiveAndRefund(UUID requestId) {
        Map<String, Object> returnRequest = findForUpdate(requestId);
        String requestStatus = String.valueOf(returnRequest.get("status"));
        if (!"APPROVED".equals(requestStatus) && !"REFUND_FAILED".equals(requestStatus)) {
            throw new ApiException("Only approved returns can be received", HttpStatus.CONFLICT);
        }

        UUID orderId = UUID.fromString(String.valueOf(returnRequest.get("order_id")));
        Payment payment = payments.findByOrderId(orderId)
                .orElseThrow(() -> new ApiException("Order payment not found", HttpStatus.NOT_FOUND));
        String nextStatus;
        String reference = null;

        if ("RAZORPAY".equals(payment.getProvider())) {
            if (payment.getStatus() != PaymentStatus.SUCCESS) {
                throw new ApiException("Only successfully paid orders can be refunded", HttpStatus.CONFLICT);
            }
            BigDecimal remaining = payment.getAmount().subtract(payment.getRefundAmount());
            if (remaining.signum() <= 0) {
                throw new ApiException("This payment has no refundable balance", HttpStatus.CONFLICT);
            }
            Integer attempts = jdbc.queryForObject("""
                    SELECT COUNT(*)
                    FROM payment_refunds
                    WHERE idempotency_key LIKE ?
                    """, Integer.class, "return-" + requestId + "-%");
            String idempotencyKey = "return-" + requestId + "-" + (attempts == null ? 1 : attempts + 1);
            Map<String, Object> refund = paymentOperations.refund(payment.getId(), remaining,
                    "Approved customer return", idempotencyKey);
            reference = String.valueOf(refund.get("refundId"));
            nextStatus = "REFUND_INITIATED";
        } else if (payment.getStatus() == PaymentStatus.SUCCESS) {
            nextStatus = "MANUAL_REFUND_REQUIRED";
        } else {
            nextStatus = "CLOSED_NO_PAYMENT";
        }

        jdbc.update("""
                UPDATE return_requests
                SET status = ?, refund_reference = ?, updated_at = ?
                WHERE id = ?
                """, nextStatus, reference, now(), requestId);
        if ("MANUAL_REFUND_REQUIRED".equals(nextStatus)) {
            notifications.refundUpdate(customerEmail(requestId), orderId,
                    "return:" + requestId + ":manual-refund-required",
                    nextStatus, payment.getAmount(), null);
        }
        return find(requestId);
    }

    @Transactional
    public Map<String, Object> recordManualRefund(UUID requestId, String reference) {
        if (reference == null || reference.isBlank()) {
            throw new ApiException("A manual refund reference is required", HttpStatus.BAD_REQUEST);
        }
        int updated = jdbc.update("""
                UPDATE return_requests
                SET status = 'REFUND_RECORDED', refund_reference = ?, updated_at = ?
                WHERE id = ? AND status = 'MANUAL_REFUND_REQUIRED'
                """, reference.trim(), now(), requestId);
        if (updated == 0) {
            if (!exists(requestId)) throw new ApiException("Return request not found", HttpStatus.NOT_FOUND);
            throw new ApiException("This return is not awaiting a manual refund", HttpStatus.CONFLICT);
        }
        Map<String, Object> returnRequest = find(requestId);
        UUID orderId = UUID.fromString(String.valueOf(returnRequest.get("order_id")));
        Payment payment = payments.findByOrderId(orderId)
                .orElseThrow(() -> new ApiException("Order payment not found", HttpStatus.NOT_FOUND));
        payment.setStatus(PaymentStatus.REFUNDED);
        payment.setRefundAmount(payment.getAmount());
        payment.setUpdatedAt(Instant.now());
        payments.save(payment);
        jdbc.update("UPDATE orders SET payment_status = 'REFUNDED', updated_at = ? WHERE id = ?",
                now(), orderId);
        promotions.reverseEarnedPoints(orderId);
        promotions.restoreRedeemedPoints(orderId);
        notifications.refundUpdate(customerEmail(requestId), orderId,
                "return:" + requestId + ":manual-refund",
                "REFUND_COMPLETED", payment.getAmount(), reference.trim());
        return returnRequest;
    }

    private String customerEmail(UUID requestId) {
        return jdbc.queryForObject("""
                SELECT u.email
                FROM return_requests r
                JOIN users u ON u.id = r.user_id
                WHERE r.id = ?
                """, String.class, requestId);
    }

    private boolean exists(UUID id) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM return_requests WHERE id = ?)", Boolean.class, id));
    }

    private Map<String, Object> find(UUID id) {
        try {
            return jdbc.queryForMap("""
                    SELECT id, order_id, reason, customer_note, admin_note,
                           status, refund_reference, requested_at, updated_at
                    FROM return_requests WHERE id = ?
                    """, id);
        } catch (org.springframework.dao.EmptyResultDataAccessException exception) {
            throw new ApiException("Return request not found", HttpStatus.NOT_FOUND);
        }
    }

    private Map<String, Object> findForUpdate(UUID id) {
        try {
            return jdbc.queryForMap("""
                    SELECT id, order_id, reason, customer_note, admin_note,
                           status, refund_reference, requested_at, updated_at
                    FROM return_requests WHERE id = ? FOR UPDATE
                    """, id);
        } catch (org.springframework.dao.EmptyResultDataAccessException exception) {
            throw new ApiException("Return request not found", HttpStatus.NOT_FOUND);
        }
    }

    private static Timestamp now() {
        return Timestamp.from(Instant.now());
    }
}
