package com.shopsphere.payment;

import com.shopsphere.order.OrderService;
import java.math.BigDecimal;
import java.util.Map;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class PaymentScheduler {
    private final OrderService orders; private final PaymentRepository payments; private final RazorpayService razorpay; private final PaymentOperationsService operations; private final OrderPaymentFacade facade;
    public PaymentScheduler(OrderService orders, PaymentRepository payments, RazorpayService razorpay, PaymentOperationsService operations, OrderPaymentFacade facade) { this.orders=orders; this.payments=payments; this.razorpay=razorpay; this.operations=operations; this.facade=facade; }

    @Scheduled(fixedDelayString = "${app.payment.reconcile-scan-ms:180000}")
    public void reconcilePendingPayments() {
        boolean providerChecksCompleted = true;
        for (Payment payment : payments.findByStatusAndProviderOrderIdIsNotNull(PaymentStatus.PENDING)) {
            try {
                for (Map<String,Object> candidate : razorpay.fetchPaymentsForOrder(payment.getProviderOrderId())) {
                    String expectedMethod = "UPI".equals(payment.getPaymentMethod()) ? "upi" : "card";
                    if (!expectedMethod.equals(candidate.get("method"))) continue;
                    String providerPaymentId = String.valueOf(candidate.get("id"));
                    String status = String.valueOf(candidate.get("status"));
                    if ("captured".equals(status)
                            && candidate.get("amount") instanceof Number amount
                            && amount.longValue() == payment.getAmount().multiply(new BigDecimal("100")).longValue()) {
                        facade.captureFromWebhook(payment.getOrder().getId(), payment.getProviderOrderId(), providerPaymentId);
                        break;
                    }
                    if ("failed".equals(status)) { orders.failRazorpayPaymentBySystem(payment.getOrder().getId(), providerPaymentId); }
                }
            } catch (RuntimeException ignored) {
                providerChecksCompleted = false;
                // A transient provider/network error must never cause a pending payment to be marked failed.
            }
        }
        // Do not release reservations when any provider lookup failed: the transaction may have succeeded remotely.
        if (providerChecksCompleted) orders.expirePendingRazorpayOrders();
        operations.retryAutomaticLateCaptureRefunds();
    }
}
