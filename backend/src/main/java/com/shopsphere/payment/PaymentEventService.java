package com.shopsphere.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shopsphere.order.Order;
import com.shopsphere.order.OrderRepository;
import com.shopsphere.notification.EmailNotificationOutbox;
import com.shopsphere.promotion.PromotionService;
import java.util.UUID;
import java.math.BigDecimal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentEventService {
    private final JdbcTemplate jdbc; private final ObjectMapper mapper; private final OrderRepository orders;
    private final PaymentRepository payments; private final OrderPaymentFacade facade; private final RazorpayService razorpay;
    private final PromotionService promotions;
    private final EmailNotificationOutbox notifications;
    public PaymentEventService(JdbcTemplate jdbc, ObjectMapper mapper, OrderRepository orders, PaymentRepository payments, OrderPaymentFacade facade, RazorpayService razorpay, PromotionService promotions, EmailNotificationOutbox notifications) {
        this.jdbc=jdbc; this.mapper=mapper; this.orders=orders; this.payments=payments; this.facade=facade; this.razorpay=razorpay; this.promotions=promotions; this.notifications=notifications;
    }
    @Transactional
    public void accept(String eventId, String eventType, String paymentId, String orderId, String payload, boolean valid) {
        if (!valid) throw new IllegalArgumentException("Invalid Razorpay webhook signature");
        int inserted = jdbc.update("INSERT INTO payment_events(id,provider,provider_event_id,event_type,provider_payment_id,provider_order_id,payload,signature_valid) VALUES (?,?,?,?,?,?,?::jsonb,true) ON CONFLICT (provider,provider_event_id) DO NOTHING", UUID.randomUUID(),"RAZORPAY",eventId,eventType,paymentId,orderId,payload);
        if (inserted == 0) return;
        process(eventId, eventType, paymentId, orderId);
        jdbc.update("UPDATE payment_events SET processed=true, processed_at=now() WHERE provider='RAZORPAY' AND provider_event_id=?", eventId);
    }
    private void process(String eventId, String type, String paymentId, String providerOrderId) {
        if ("refund.processed".equals(type) || "refund.failed".equals(type)) {
            // The refund ID is stored in the signed payload; update only the provider status, never the event payload.
            String providerRefundId = jdbc.queryForObject("SELECT payload->'payload'->'refund'->'entity'->>'id' FROM payment_events WHERE provider_event_id=? AND provider='RAZORPAY'", String.class, eventId);
            var refundRows = jdbc.queryForList("SELECT payment_id, amount FROM payment_refunds WHERE provider_refund_id=?", providerRefundId);
            if (refundRows.isEmpty()) throw new IllegalStateException("Refund event arrived before its local refund record; retry webhook delivery");
            BigDecimal failedAmount = (BigDecimal) refundRows.get(0).get("amount");
            UUID refundPaymentId = refundRows.get(0).get("payment_id") instanceof UUID id
                    ? id
                    : UUID.fromString(String.valueOf(refundRows.get(0).get("payment_id")));
            Payment refundPayment = payments.findById(refundPaymentId).orElse(null);
            jdbc.update("UPDATE payment_refunds SET status=?, updated_at=now() WHERE provider_refund_id=?",
                    "refund.processed".equals(type) ? "PROCESSED" : "FAILED", providerRefundId);
            if (refundPayment != null) {
                String refundStatus = "refund.processed".equals(type)
                        ? "REFUND_COMPLETED"
                        : "REFUND_FAILED";
                notifications.refundUpdate(refundPayment.getOrder().getUser().getEmail(),
                        refundPayment.getOrder().getId(),
                        "refund:" + providerRefundId + ":"
                                + ("refund.processed".equals(type) ? "processed" : "failed"),
                        refundStatus, failedAmount, providerRefundId);
            }
            if (paymentId != null) {
                refundPayment = payments.findByProviderPaymentId(paymentId).orElse(refundPayment);
                if (refundPayment != null && "refund.failed".equals(type) && failedAmount != null) {
                    refundPayment.setRefundAmount(refundPayment.getRefundAmount().subtract(failedAmount).max(BigDecimal.ZERO)); payments.save(refundPayment);
                }
                if (refundPayment != null && "refund.processed".equals(type)) {
                    BigDecimal processed = jdbc.queryForObject("SELECT COALESCE(SUM(amount),0) FROM payment_refunds WHERE payment_id=? AND status='PROCESSED'", BigDecimal.class, refundPayment.getId());
                    if (processed != null && processed.compareTo(refundPayment.getAmount()) >= 0) {
                        refundPayment.setStatus(PaymentStatus.REFUNDED); payments.save(refundPayment);
                        UUID refundedOrderId = refundPayment.getOrder().getId();
                        jdbc.update("UPDATE orders SET payment_status='REFUNDED', updated_at=now() WHERE id=?", refundedOrderId);
                        promotions.reverseEarnedPoints(refundedOrderId);
                        promotions.restoreRedeemedPoints(refundedOrderId);
                        jdbc.update("""
                                UPDATE return_requests
                                SET status = 'REFUNDED', updated_at = now()
                                WHERE order_id = ? AND refund_reference = ? AND status = 'REFUND_INITIATED'
                                """, refundedOrderId, providerRefundId);
                    }
                }
                if (refundPayment != null && "refund.failed".equals(type)) {
                    jdbc.update("""
                            UPDATE return_requests
                            SET status = 'REFUND_FAILED',
                                admin_note = concat_ws(E'\\n', admin_note, 'Payment provider refund failed; retry required.'),
                                updated_at = now()
                            WHERE order_id = ? AND refund_reference = ? AND status = 'REFUND_INITIATED'
                            """, refundPayment.getOrder().getId(), providerRefundId);
                }
            }
            return;
        }
        if (providerOrderId == null) return;
        Payment payment = payments.findByProviderOrderId(providerOrderId).orElse(null);
        if (payment == null) return;
        UUID orderId = payment.getOrder().getId();
        if ("order.paid".equals(type) && paymentId == null) {
            paymentId = razorpay.fetchPaymentsForOrder(providerOrderId).stream()
                    .filter(candidate -> "captured".equals(candidate.get("status")))
                    .map(candidate -> String.valueOf(candidate.get("id"))).findFirst().orElse(null);
        }
        if (paymentId == null) return;
        if ("payment.captured".equals(type) || "order.paid".equals(type)) facade.captureFromWebhook(orderId, providerOrderId, paymentId);
        else if ("payment.failed".equals(type)) facade.failFromWebhook(orderId, paymentId);
    }
}
