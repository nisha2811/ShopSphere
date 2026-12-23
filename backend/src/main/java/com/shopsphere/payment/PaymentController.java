package com.shopsphere.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shopsphere.exception.ApiException;
import com.shopsphere.order.Order;
import com.shopsphere.order.OrderService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payments/razorpay")
public class PaymentController {
    private final OrderService orders; private final RazorpayService razorpay; private final PaymentRepository payments;
    private final PaymentEventService events; private final PaymentOperationsService operations; private final ObjectMapper mapper; private final OrderPaymentFacade facade;
    public PaymentController(OrderService orders, RazorpayService razorpay, PaymentRepository payments,
            PaymentEventService events, PaymentOperationsService operations, ObjectMapper mapper, OrderPaymentFacade facade) {
        this.orders=orders; this.razorpay=razorpay; this.payments=payments; this.events=events; this.operations=operations; this.mapper=mapper; this.facade=facade;
    }
    public record CreateOrderRequest(@NotBlank @Size(min=5,max=1000) String shippingAddress,
            @NotBlank @Size(max=100) String idempotencyKey, @Size(max=40) String couponCode,
            @jakarta.validation.constraints.Min(0) int pointsToRedeem) {}
    public record VerifyRequest(@NotBlank String shopsphereOrderId, @NotBlank String razorpayOrderId, @NotBlank String razorpayPaymentId, @NotBlank String razorpaySignature) {}
    public record CheckoutResponse(String keyId, String razorpayOrderId, String shopsphereOrderId, long amount, String currency, String name, String description) {}
    public record RefundRequest(@NotNull BigDecimal amount, @Size(max=500) String reason, @NotBlank @Size(max=100) String idempotencyKey) {}
    public record SettlementRequest(@NotBlank String settlementId, @NotNull BigDecimal amount, @NotNull LocalDate settlementDate, @Size(max=1000) String notes) {}

    @PostMapping("/order")
    public CheckoutResponse createOrder(Authentication auth, @Valid @RequestBody CreateOrderRequest request) {
        Order order = orders.createPendingCardOrder(auth.getName(), request.shippingAddress(),
                request.couponCode(), request.pointsToRedeem(), request.idempotencyKey());
        Payment payment = payments.findByOrderId(order.getId()).orElseThrow();
        if (payment.getStatus() != PaymentStatus.PENDING) throw new ApiException("This checkout has expired or failed. Start a new checkout.", HttpStatus.CONFLICT);
        if (payment.getProviderOrderId() == null) {
            long paise = order.getTotal().multiply(new BigDecimal("100")).setScale(0, RoundingMode.UNNECESSARY).longValueExact();
            try {
                String razorpayOrderId = razorpay.createOrder(paise, "ss-" + order.getId().toString().replace("-", "").substring(0,24), order.getId().toString());
                orders.attachRazorpayOrder(order.getId(), razorpayOrderId);
                payment = payments.findByOrderId(order.getId()).orElseThrow();
            } catch (RuntimeException ex) { orders.markRazorpayOrderFailed(order.getId()); throw ex; }
        }
        return new CheckoutResponse(razorpay.getKeyId(), payment.getProviderOrderId(), order.getId().toString(),
                order.getTotal().multiply(new BigDecimal("100")).longValueExact(), "INR", "ShopSphere", "Order #"+order.getId().toString().substring(0,8));
    }

    @PostMapping("/verify")
    public Order verify(Authentication auth, @Valid @RequestBody VerifyRequest request) {
        UUID id; try { id=UUID.fromString(request.shopsphereOrderId()); } catch (Exception ex) { throw new ApiException("Invalid ShopSphere order ID", HttpStatus.BAD_REQUEST); }
        orders.get(auth.getName(), id);
        Payment p=payments.findByOrderId(id).orElseThrow(() -> new ApiException("Payment not found", HttpStatus.NOT_FOUND));
        if (!request.razorpayOrderId().equals(p.getProviderOrderId()) || !razorpay.verifySignature(request.razorpayOrderId(),request.razorpayPaymentId(),request.razorpaySignature())) throw new ApiException("Payment signature or order verification failed", HttpStatus.BAD_REQUEST);
        long expected=p.getAmount().multiply(new BigDecimal("100")).setScale(0,RoundingMode.UNNECESSARY).longValueExact();
        String expectedMethod = "UPI".equals(p.getPaymentMethod()) ? "upi" : "card";
        if (!razorpay.isCapturedPaymentForOrder(request.razorpayPaymentId(),request.razorpayOrderId(),expected,expectedMethod)) throw new ApiException("Razorpay has not captured this payment yet", HttpStatus.CONFLICT);
        return facade.captureFromWebhook(id, request.razorpayOrderId(), request.razorpayPaymentId());
    }

    @PostMapping("/webhook")
    public Map<String,String> webhook(@RequestHeader(value="X-Razorpay-Signature", required=false) String signature,
            @RequestHeader(value="X-Razorpay-Event-Id", required=false) String eventId, @RequestBody String body) throws Exception {
        if (!razorpay.verifyWebhookSignature(body, signature)) throw new ApiException("Invalid webhook signature", HttpStatus.BAD_REQUEST);
        JsonNode root=mapper.readTree(body); String type=root.path("event").asText("unknown");
        JsonNode payment=root.path("payload").path("payment").path("entity");
        JsonNode refund=root.path("payload").path("refund").path("entity");
        JsonNode order=root.path("payload").path("order").path("entity");
        String paymentId=payment.path("id").asText(refund.path("payment_id").asText(null));
        String providerOrderId=payment.path("order_id").asText(order.path("id").asText(null));
        if (eventId == null || eventId.isBlank()) throw new ApiException("Missing Razorpay event ID header", HttpStatus.BAD_REQUEST);
        events.accept(eventId,type,paymentId,providerOrderId,body,true);
        return Map.of("received","true");
    }

    @PostMapping("/admin/payments/{paymentId}/refund") @PreAuthorize("hasRole('ADMIN')")
    public Map<String,Object> refund(@PathVariable UUID paymentId, @Valid @RequestBody RefundRequest request) {
        return operations.refund(paymentId,request.amount(),request.reason(),request.idempotencyKey());
    }
    @PostMapping("/admin/payments/{paymentId}/reconcile") @PreAuthorize("hasRole('ADMIN')")
    public Map<String,Object> reconcile(@PathVariable UUID paymentId) { return operations.reconcilePayment(paymentId); }
    @GetMapping("/admin/payments") @PreAuthorize("hasRole('ADMIN')")
    public java.util.List<Map<String,Object>> listPayments() { return operations.listPayments(); }
    @GetMapping("/admin/settlements") @PreAuthorize("hasRole('ADMIN')")
    public java.util.List<Map<String,Object>> listSettlements() { return operations.listSettlements(); }
    @GetMapping("/admin/metrics") @PreAuthorize("hasRole('ADMIN')")
    public Map<String,Object> metrics() { return operations.metrics(); }
    @GetMapping("/admin/payments/{paymentId}/history") @PreAuthorize("hasRole('ADMIN')")
    public java.util.List<Map<String,Object>> history(@PathVariable UUID paymentId) { return operations.paymentHistory(paymentId); }
    @PostMapping("/admin/settlements") @PreAuthorize("hasRole('ADMIN')")
    public Map<String,String> settlement(@Valid @RequestBody SettlementRequest request) {
        operations.importSettlement(request.settlementId(),request.amount(),request.settlementDate(),request.notes()); return Map.of("status","IMPORTED");
    }
}
