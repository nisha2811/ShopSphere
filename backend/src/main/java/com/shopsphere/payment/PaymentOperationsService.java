package com.shopsphere.payment;

import com.shopsphere.notification.EmailNotificationOutbox;
import com.shopsphere.exception.ApiException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;

@Service
public class PaymentOperationsService {
    private final PaymentRepository payments; private final RazorpayService razorpay; private final JdbcTemplate jdbc; private final TransactionTemplate transactionTemplate;
    private final EmailNotificationOutbox notifications;
    public PaymentOperationsService(PaymentRepository payments, RazorpayService razorpay, JdbcTemplate jdbc,
            PlatformTransactionManager transactionManager, EmailNotificationOutbox notifications) {
        this.payments=payments; this.razorpay=razorpay; this.jdbc=jdbc; this.transactionTemplate=new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.notifications=notifications;
    }

    @Transactional
    public Map<String,Object> refund(UUID paymentId, BigDecimal amount, String reason, String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 100) throw new ApiException("A valid idempotency key is required", HttpStatus.BAD_REQUEST);
        Payment payment = payments.findByIdForUpdate(paymentId).orElseThrow(() -> new ApiException("Payment not found", HttpStatus.NOT_FOUND));
        var existing = jdbc.queryForList("SELECT payment_id,provider_refund_id,status FROM payment_refunds WHERE idempotency_key=?", idempotencyKey);
        if (!existing.isEmpty()) {
            if (!paymentId.equals(existing.get(0).get("payment_id"))) throw new ApiException("Refund idempotency key was used for another payment", HttpStatus.CONFLICT);
            return Map.of("refundId", String.valueOf(existing.get(0).get("provider_refund_id")), "status", String.valueOf(existing.get(0).get("status")));
        }
        if (!"RAZORPAY".equals(payment.getProvider()) || payment.getStatus() != PaymentStatus.SUCCESS || payment.getProviderPaymentId() == null)
            throw new ApiException("Only captured Razorpay payments can be refunded", HttpStatus.CONFLICT);
        if (amount == null || amount.signum() <= 0 || amount.scale() > 2) throw new ApiException("Refund amount must be positive with at most two decimals", HttpStatus.BAD_REQUEST);
        BigDecimal remaining = payment.getAmount().subtract(payment.getRefundAmount());
        if (amount.compareTo(remaining) > 0) throw new ApiException("Refund exceeds the remaining captured amount", HttpStatus.CONFLICT);
        long paise = amount.multiply(new BigDecimal("100")).setScale(0, RoundingMode.UNNECESSARY).longValueExact();
        Map<String,Object> response = razorpay.createRefund(payment.getProviderPaymentId(), paise, idempotencyKey, reason == null ? "Customer refund" : reason);
        String providerRefundId = String.valueOf(response.get("id")); String status = String.valueOf(response.getOrDefault("status", "pending"));
        jdbc.update("INSERT INTO payment_refunds(id,payment_id,provider_refund_id,amount,status,reason,idempotency_key,updated_at) VALUES (?,?,?,?,?,?,?,now())", UUID.randomUUID(), paymentId, providerRefundId, amount, status.toUpperCase(), reason, idempotencyKey);
        BigDecimal totalRefunded = payment.getRefundAmount().add(amount); payment.setRefundAmount(totalRefunded);
        if (totalRefunded.compareTo(payment.getAmount()) == 0 && "processed".equalsIgnoreCase(status)) {
            payment.setStatus(PaymentStatus.REFUNDED);
            jdbc.update("UPDATE orders SET payment_status='REFUNDED', updated_at=now() WHERE id=(SELECT order_id FROM payments WHERE id=?)", paymentId);
        }
        payment.setUpdatedAt(Instant.now()); payments.save(payment);
        String refundNotificationStatus = "processed".equalsIgnoreCase(status)
                ? "REFUND_COMPLETED"
                : "REFUND_INITIATED";
        notifications.refundUpdate(payment.getOrder().getUser().getEmail(), payment.getOrder().getId(),
                "refund:" + providerRefundId + ":"
                        + ("processed".equalsIgnoreCase(status) ? "processed" : "initiated"),
                refundNotificationStatus, amount, providerRefundId);
        return Map.of("refundId", providerRefundId, "status", status, "amount", amount);
    }

    @Transactional
    public Map<String,Object> reconcilePayment(UUID paymentId) {
        Payment payment = payments.findById(paymentId).orElseThrow(() -> new ApiException("Payment not found", HttpStatus.NOT_FOUND));
        if (payment.getProviderPaymentId() == null) return Map.of("status", "PENDING_PROVIDER_PAYMENT", "matched", false);
        Map<String,Object> provider = razorpay.fetchPayment(payment.getProviderPaymentId());
        boolean matches = payment.getProviderOrderId().equals(provider.get("order_id"))
                && "INR".equals(provider.get("currency"))
                && provider.get("amount") instanceof Number n
                && n.longValue() == payment.getAmount().multiply(new BigDecimal("100")).longValue();
        jdbc.update("UPDATE payments SET last_reconciled_at=now() WHERE id=?", paymentId);
        String providerStatus = String.valueOf(provider.get("status"));
        String runStatus = matches && (("captured".equals(providerStatus) && payment.getStatus() == PaymentStatus.SUCCESS)
                || ("failed".equals(providerStatus) && payment.getStatus() == PaymentStatus.FAILED)) ? "MATCHED" : "MISMATCHED";
        jdbc.update("INSERT INTO payment_reconciliation_runs(id,run_type,status,total_checked,matched,mismatched,details,completed_at) VALUES (?,?,?,?,?,?,?::jsonb,now())",
                UUID.randomUUID(), "PAYMENT", runStatus, 1, "MATCHED".equals(runStatus) ? 1 : 0, "MATCHED".equals(runStatus) ? 0 : 1,
                "{\"paymentId\":\"" + paymentId + "\",\"providerStatus\":\"" + providerStatus + "\"}");
        return Map.of("matched", matches, "reconciliationStatus", runStatus, "providerStatus", providerStatus, "shopsphereStatus", payment.getStatus().name(), "providerPaymentId", payment.getProviderPaymentId());
    }

    public void retryAutomaticLateCaptureRefunds() {
        var candidates = jdbc.queryForList("SELECT p.id, p.refund_amount, p.amount, (SELECT COUNT(*) FROM payment_refunds r WHERE r.payment_id=p.id) AS attempts FROM payments p WHERE p.status='SUCCESS' AND p.failure_reason LIKE 'Payment captured after order cancellation%' AND NOT EXISTS (SELECT 1 FROM payment_refunds r WHERE r.payment_id=p.id AND r.status IN ('PENDING','CREATED','PROCESSED'))");
        for (Map<String,Object> row : candidates) {
            UUID id = row.get("id") instanceof UUID value ? value : UUID.fromString(String.valueOf(row.get("id")));
            BigDecimal remaining = ((BigDecimal) row.get("amount")).subtract((BigDecimal) row.get("refund_amount"));
            if (remaining.signum() <= 0) continue;
            int attempts = ((Number) row.get("attempts")).intValue();
            String retryKey = attempts == 0 ? "late-capture-" + id : "late-capture-" + id + "-retry-" + attempts;
            try { transactionTemplate.executeWithoutResult(status -> refund(id, remaining, "Automatic retry: late captured payment refund", retryKey)); }
            catch (RuntimeException ex) { org.slf4j.LoggerFactory.getLogger(PaymentOperationsService.class).warn("Automatic late-capture refund retry failed for payment {}", id); }
        }
    }

    public java.util.List<Map<String,Object>> listPayments() {
        return jdbc.queryForList("SELECT id, order_id, provider, provider_order_id, provider_payment_id, payment_method, status, amount, refund_amount, failure_reason, created_at, updated_at FROM payments ORDER BY created_at DESC LIMIT 100");
    }

    public java.util.List<Map<String,Object>> listSettlements() {
        return jdbc.queryForList("SELECT provider_settlement_id, settlement_amount, currency, settlement_date, status, imported_at, notes FROM settlement_reconciliation ORDER BY settlement_date DESC, imported_at DESC LIMIT 100");
    }

    public Map<String,Object> metrics() {
        Integer pending = jdbc.queryForObject("SELECT COUNT(*) FROM payments WHERE status='PENDING'", Integer.class);
        Integer failed = jdbc.queryForObject("SELECT COUNT(*) FROM payments WHERE status='FAILED'", Integer.class);
        Integer unprocessed = jdbc.queryForObject("SELECT COUNT(*) FROM payment_events WHERE processed=false", Integer.class);
        Integer pendingRefunds = jdbc.queryForObject("SELECT COUNT(*) FROM payment_refunds WHERE status IN ('PENDING','CREATED')", Integer.class);
        Integer failedRefunds = jdbc.queryForObject("SELECT COUNT(*) FROM payment_refunds WHERE status='FAILED'", Integer.class);
        Integer activeReservations = jdbc.queryForObject("SELECT COUNT(*) FROM inventory_reservations WHERE status='ACTIVE'", Integer.class);
        return Map.of("pendingPayments", pending, "failedPayments", failed, "unprocessedWebhookEvents", unprocessed, "pendingRefunds", pendingRefunds, "failedRefunds", failedRefunds, "activeInventoryReservations", activeReservations);
    }

    public java.util.List<Map<String,Object>> paymentHistory(UUID paymentId) {
        if (!payments.existsById(paymentId)) throw new ApiException("Payment not found", HttpStatus.NOT_FOUND);
        return jdbc.queryForList("SELECT event_type, provider_event_id, provider_payment_id, provider_order_id, signature_valid, processed, processing_error, received_at, processed_at FROM payment_events WHERE provider_payment_id=(SELECT provider_payment_id FROM payments WHERE id=?) OR provider_order_id=(SELECT provider_order_id FROM payments WHERE id=?) ORDER BY received_at", paymentId, paymentId);
    }

    @Transactional
    public void importSettlement(String settlementId, BigDecimal amount, LocalDate date, String notes) {
        try {
            BigDecimal capturedGross = jdbc.queryForObject("SELECT COALESCE(SUM(amount),0) FROM payments WHERE provider='RAZORPAY' AND status IN ('SUCCESS','REFUNDED') AND CAST(updated_at AS date)=?", BigDecimal.class, date);
            String status = capturedGross != null && capturedGross.compareTo(amount) == 0 ? "MATCHED_GROSS" : "MISMATCHED_GROSS";
            jdbc.update("INSERT INTO settlement_reconciliation(id,provider_settlement_id,settlement_amount,settlement_date,status,notes) VALUES (?,?,?,?,?,?)", UUID.randomUUID(), settlementId, amount, date, status, (notes == null ? "" : notes) + " | captured gross=" + capturedGross + "; fees/refunds/adjustments require line-item reconciliation");
        } catch (org.springframework.dao.DuplicateKeyException ex) { throw new ApiException("Settlement was already imported", HttpStatus.CONFLICT); }
    }
}
