package com.shopsphere.payment;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import com.shopsphere.exception.ApiException;

@Service
public class RazorpayService {
    private final String keyId;
    private final String keySecret;
    private final RestClient client;
    private final String webhookSecret;

    public RazorpayService(@Value("${app.razorpay.key-id:}") String keyId,
            @Value("${app.razorpay.key-secret:}") String keySecret,
            @Value("${app.razorpay.base-url:https://api.razorpay.com/v1}") String baseUrl,
            @Value("${app.razorpay.webhook-secret:}") String webhookSecret) {
        this.keyId = keyId;
        this.keySecret = keySecret;
        this.webhookSecret = webhookSecret;
        this.client = RestClient.builder()
                .baseUrl(baseUrl)
                .defaultHeaders(headers -> headers.setBasicAuth(keyId, keySecret))
                .build();
    }

    public String getKeyId() {
        ensureConfigured();
        return keyId;
    }

    @SuppressWarnings("unchecked")
    public String createOrder(long amountPaise, String receipt, String shopsphereOrderId) {
        ensureConfigured();
        try {
            Map<String, Object> request = Map.of(
                    "amount", amountPaise,
                    "currency", "INR",
                    "receipt", receipt,
                    "notes", Map.of("shopsphere_order_id", shopsphereOrderId));
            Map<String, Object> response = client.post().uri("/orders").body(request)
                    .retrieve().body(Map.class);
            Object id = response == null ? null : response.get("id");
            if (!(id instanceof String value) || value.isBlank()) {
                throw new ApiException("Razorpay did not return an order ID", HttpStatus.BAD_GATEWAY);
            }
            return value;
        } catch (RestClientException ex) {
            throw new ApiException("Unable to create Razorpay order. Check Test Mode keys and try again.",
                    HttpStatus.BAD_GATEWAY);
        }
    }

    public boolean verifySignature(String orderId, String paymentId, String signature) {
        ensureConfigured();
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(keySecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal((orderId + "|" + paymentId).getBytes(StandardCharsets.UTF_8));
            byte[] supplied = HexFormat.of().parseHex(signature);
            return MessageDigest.isEqual(digest, supplied);
        } catch (Exception ex) {
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    public boolean isCapturedPaymentForOrder(String paymentId, String orderId, long expectedAmountPaise,
            String expectedMethod) {
        ensureConfigured();
        try {
            Map<String, Object> payment = client.get().uri("/payments/{id}", paymentId)
                    .retrieve().body(Map.class);
            if (payment == null) return false;
            return orderId.equals(payment.get("order_id"))
                    && "captured".equals(payment.get("status"))
                    && "INR".equals(payment.get("currency"))
                    && expectedMethod.equals(payment.get("method"))
                    && payment.get("amount") instanceof Number amount
                    && amount.longValue() == expectedAmountPaise;
        } catch (RestClientException ex) {
            throw new ApiException("Unable to confirm payment status with Razorpay. Please retry.",
                    HttpStatus.BAD_GATEWAY);
        }
    }



    @SuppressWarnings("unchecked")
    public java.util.List<Map<String,Object>> fetchPaymentsForOrder(String orderId) {
        ensureConfigured();
        try {
            Map<String,Object> response = client.get().uri("/orders/{id}/payments", orderId).retrieve().body(Map.class);
            Object items = response == null ? null : response.get("items");
            if (items instanceof java.util.List<?> list) return (java.util.List<Map<String,Object>>) list;
            return java.util.List.of();
        } catch (RestClientException ex) { throw new ApiException("Unable to reconcile pending Razorpay order", HttpStatus.BAD_GATEWAY); }
    }

    public boolean verifyWebhookSignature(String body, String signature) {
        if (webhookSecret == null || webhookSecret.isBlank() || signature == null) return false;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(webhookSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal(body.getBytes(StandardCharsets.UTF_8));
            return MessageDigest.isEqual(digest, HexFormat.of().parseHex(signature));
        } catch (Exception ex) { return false; }
    }

    @SuppressWarnings("unchecked")
    public Map<String,Object> createRefund(String paymentId, long amountPaise, String idempotencyKey, String reason) {
        ensureConfigured();
        try {
            Map<String,Object> response = client.post().uri("/payments/{id}/refund", paymentId)
                    .header("X-Idempotency-Key", idempotencyKey)
                    .body(Map.of("amount", amountPaise, "notes", Map.of("reason", reason)))
                    .retrieve().body(Map.class);
            if (response == null || !(response.get("id") instanceof String id) || id.isBlank())
                throw new ApiException("Razorpay did not return a refund ID", HttpStatus.BAD_GATEWAY);
            return response;
        } catch (RestClientException ex) {
            throw new ApiException("Razorpay refund request failed; reconcile the provider status before retrying.", HttpStatus.BAD_GATEWAY);
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String,Object> fetchPayment(String paymentId) {
        ensureConfigured();
        try { return client.get().uri("/payments/{id}", paymentId).retrieve().body(Map.class); }
        catch (RestClientException ex) { throw new ApiException("Unable to fetch payment from Razorpay", HttpStatus.BAD_GATEWAY); }
    }

    private void ensureConfigured() {
        if (keyId == null || keyId.isBlank() || keySecret == null || keySecret.isBlank()) {
            throw new ApiException("Razorpay is not configured. Set RAZORPAY_KEY_ID and RAZORPAY_KEY_SECRET.",
                    HttpStatus.SERVICE_UNAVAILABLE);
        }
    }
}
