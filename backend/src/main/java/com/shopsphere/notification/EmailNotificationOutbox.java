package com.shopsphere.notification;

import com.shopsphere.auth.EmailService;
import com.shopsphere.order.Order;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class EmailNotificationOutbox
{
    private static final Logger log = LoggerFactory.getLogger(EmailNotificationOutbox.class);
    private static final int BATCH_SIZE = 20;

    private final JdbcTemplate jdbc;
    private final EmailService email;
    private final TransactionTemplate transaction;

    public EmailNotificationOutbox(
            JdbcTemplate jdbc,
            EmailService email,
            PlatformTransactionManager transactionManager)
    {
        this.jdbc = jdbc;
        this.email = email;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    public void orderStatusChanged(Order order)
    {
        String status = order.getStatus().name();
        String subject;
        String heading;
        String message;
        String details = "Order: #" + order.getId().toString().substring(0, 8).toUpperCase()
                + "\nOrder total: ₹" + amount(order.getTotal());

        switch (status)
        {
            case "SHIPPED" ->
            {
                subject = "Your ShopSphere order is on its way";
                heading = "Your order has shipped";
                message = "Your ShopSphere order is on its way. Use the tracking details below to follow its journey.";
                if (order.getShippingCarrier() != null && !order.getShippingCarrier().isBlank())
                    details += "\nCarrier: " + order.getShippingCarrier();
                if (order.getTrackingNumber() != null && !order.getTrackingNumber().isBlank())
                    details += "\nTracking number: " + order.getTrackingNumber();
                if (order.getTrackingUrl() != null && !order.getTrackingUrl().isBlank())
                    details += "\nTracking link: " + order.getTrackingUrl();
            }
            case "OUT_FOR_DELIVERY" ->
            {
                subject = "Your ShopSphere order is out for delivery";
                heading = "Your order is out for delivery";
                message = "Your order is with the delivery partner and should arrive soon.";
                details += trackingDetails(order);
            }
            case "DELIVERED" ->
            {
                subject = "Your ShopSphere order has been delivered";
                heading = "Your order has been delivered";
                message = "We hope you enjoy your purchase. Thank you for shopping with ShopSphere.";
            }
            default -> {
                return;
            }
        }

        enqueue("order:" + order.getId() + ":" + status, order.getUser().getEmail(),
                subject, heading, message, details);
    }

    public void refundUpdate(
            String recipient,
            UUID orderId,
            String eventKey,
            String status,
            BigDecimal amount,
            String reference)
    {
        String orderNumber = "#" + orderId.toString().substring(0, 8).toUpperCase();
        String value = amount == null ? "" : "\nRefund amount: ₹" + amount.setScale(2, java.math.RoundingMode.HALF_UP);
        String referenceDetail = reference == null || reference.isBlank() ? "" : "\nReference: " + reference;

        switch (status)
        {
            case "REFUND_INITIATED" -> enqueue(eventKey, recipient, "Your ShopSphere refund has been started",
                    "Refund started", "We have started processing the refund for your order " + orderNumber + ".",
                    "Order: " + orderNumber + value + referenceDetail);
            case "REFUND_COMPLETED" -> enqueue(eventKey, recipient, "Your ShopSphere refund is complete",
                    "Refund completed", "Your refund for order " + orderNumber + " has been processed.",
                    "Order: " + orderNumber + value + referenceDetail);
            case "REFUND_FAILED" -> enqueue(eventKey, recipient, "An update about your ShopSphere refund",
                    "Refund needs attention", "We could not complete the refund for order " + orderNumber
                            + ". Our support team will review it.",
                    "Order: " + orderNumber + value + referenceDetail);
            case "MANUAL_REFUND_REQUIRED" -> enqueue(eventKey, recipient, "Your ShopSphere return was received",
                    "Return received", "Your return for order " + orderNumber
                            + " was received. The refund will be issued manually and we will update you when it is recorded.",
                    "Order: " + orderNumber);
            case "RETURN_APPROVED" -> enqueue(eventKey, recipient, "Your ShopSphere return was approved",
                    "Return approved", "Your return request for order " + orderNumber + " has been approved.",
                    "Order: " + orderNumber + referenceDetail);
            case "RETURN_REJECTED" -> enqueue(eventKey, recipient, "An update about your ShopSphere return",
                    "Return request update", "Your return request for order " + orderNumber
                            + " was not approved. Contact support if you need help.",
                    "Order: " + orderNumber + referenceDetail);
            default -> throw new IllegalArgumentException("Unsupported customer notification status: " + status);
        }
    }

    public void returnRequested(String recipient, UUID orderId, UUID returnId)
    {
        String orderNumber = "#" + orderId.toString().substring(0, 8).toUpperCase();
        enqueue("return:" + returnId + ":requested", recipient,
                "We received your ShopSphere return request",
                "Return request received",
                "We received your return request for order " + orderNumber
                        + ". We will email you when it has been reviewed.",
                "Order: " + orderNumber);
    }

    public void enqueue(
            String eventKey,
            String recipient,
            String subject,
            String heading,
            String message,
            String details)
    {
        if (recipient == null || recipient.isBlank())
            throw new IllegalArgumentException("Customer email address is required for notifications");

        jdbc.update("""
                INSERT INTO email_notification_outbox
                    (id, event_key, recipient, subject, heading, message, details)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (event_key) DO NOTHING
                """, UUID.randomUUID(), eventKey, recipient, subject, heading, message, details);
    }

    @Scheduled(fixedDelayString = "${app.mail.notification-poll-ms:10000}")
    public void dispatchPending()
    {
        List<Map<String, Object>> batch = transaction.execute(status -> claimBatch());
        if (batch == null || batch.isEmpty())
            return;

        for (Map<String, Object> row : batch)
        {
            UUID id = (UUID) row.get("id");
            try
            {
                boolean sent = email.sendNotification(
                        (String) row.get("recipient"),
                        (String) row.get("subject"),
                        (String) row.get("heading"),
                        (String) row.get("message"),
                        (String) row.get("details"));
                if (sent)
                    markSent(id);
                else
                    markRetry(id, ((Number) row.get("attempts")).intValue());
            }
            catch (RuntimeException exception)
            {
                log.warn("Customer email delivery failed for outbox item {}", id);
                markRetry(id, ((Number) row.get("attempts")).intValue());
            }
        }
    }

    private List<Map<String, Object>> claimBatch()
    {
        return jdbc.queryForList("""
                WITH ready AS (
                    SELECT id
                    FROM email_notification_outbox
                    WHERE (status = 'PENDING' AND next_attempt_at <= now())
                       OR (status = 'PROCESSING' AND updated_at < now() - interval '15 minutes')
                    ORDER BY created_at
                    LIMIT ?
                    FOR UPDATE SKIP LOCKED
                )
                UPDATE email_notification_outbox AS outbox
                SET status = 'PROCESSING', updated_at = now()
                FROM ready
                WHERE outbox.id = ready.id
                RETURNING outbox.id, outbox.recipient, outbox.subject, outbox.heading,
                          outbox.message, outbox.details, outbox.attempts
                """, BATCH_SIZE);
    }

    private void markSent(UUID id)
    {
        jdbc.update("""
                UPDATE email_notification_outbox
                SET status = 'SENT', attempts = attempts + 1, sent_at = now(),
                    updated_at = now(), last_error = NULL
                WHERE id = ? AND status = 'PROCESSING'
                """, id);
    }

    private void markRetry(UUID id, int previousAttempts)
    {
        int delaySeconds = Math.min(3600, 30 * (1 << Math.min(previousAttempts, 7)));
        jdbc.update("""
                UPDATE email_notification_outbox
                SET status = 'PENDING', attempts = attempts + 1,
                    next_attempt_at = now() + (? * interval '1 second'),
                    updated_at = now(), last_error = 'Email delivery failed'
                WHERE id = ? AND status = 'PROCESSING'
                """, delaySeconds, id);
    }

    private String trackingDetails(Order order)
    {
        String details = "";
        if (order.getShippingCarrier() != null && !order.getShippingCarrier().isBlank())
            details += "\nCarrier: " + order.getShippingCarrier();
        if (order.getTrackingNumber() != null && !order.getTrackingNumber().isBlank())
            details += "\nTracking number: " + order.getTrackingNumber();
        if (order.getTrackingUrl() != null && !order.getTrackingUrl().isBlank())
            details += "\nTracking link: " + order.getTrackingUrl();
        return details;
    }

    private String amount(BigDecimal value)
    {
        return value == null ? "0.00" : value.setScale(2, java.math.RoundingMode.HALF_UP).toString();
    }
}
