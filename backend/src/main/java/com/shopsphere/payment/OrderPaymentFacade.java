package com.shopsphere.payment;

import com.shopsphere.exception.ApiException;
import com.shopsphere.order.OrderService;
import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class OrderPaymentFacade {
    private final OrderService orders; private final PaymentRepository payments; private final RazorpayService razorpay;
    private final PaymentOperationsService operations;
    public OrderPaymentFacade(OrderService orders, PaymentRepository payments, RazorpayService razorpay, PaymentOperationsService operations) {
        this.orders=orders; this.payments=payments; this.razorpay=razorpay; this.operations=operations;
    }
    public com.shopsphere.order.Order captureFromWebhook(UUID orderId, String providerOrderId, String paymentId) {
        Payment payment=payments.findByOrderId(orderId).orElseThrow(() -> new ApiException("Payment not found", HttpStatus.NOT_FOUND));
        long expected=payment.getAmount().multiply(new BigDecimal("100")).longValueExact();
        String expectedMethod = "UPI".equals(payment.getPaymentMethod()) ? "upi" : "card";
        if (!razorpay.isCapturedPaymentForOrder(paymentId, providerOrderId, expected, expectedMethod))
            throw new ApiException("Webhook payment has not been captured or does not match the order", HttpStatus.CONFLICT);
        if (payment.getOrder().getStatus() == com.shopsphere.order.OrderStatus.CANCELLED) {
            Payment late=orders.markCapturedNeedsRefund(orderId, providerOrderId, paymentId);
            operations.refund(late.getId(), late.getAmount(), "Automatic refund: payment captured after order cancellation", "late-capture-" + late.getId());
            return orders.get(late.getOrder().getUser().getEmail(), orderId);
        }
        return orders.completeRazorpayPaymentBySystem(orderId, providerOrderId, paymentId);
    }
    public void failFromWebhook(UUID orderId, String paymentId) {
        Map<String,Object> provider=razorpay.fetchPayment(paymentId);
        Payment payment=payments.findByOrderId(orderId).orElseThrow(() -> new ApiException("Payment not found", HttpStatus.NOT_FOUND));
        if (!payment.getProviderOrderId().equals(provider.get("order_id")) || !"failed".equals(provider.get("status")))
            throw new ApiException("Webhook failure does not match provider payment", HttpStatus.CONFLICT);
        orders.failRazorpayPaymentBySystem(orderId, paymentId);
    }
}
