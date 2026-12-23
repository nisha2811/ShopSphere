package com.shopsphere;

import static org.junit.jupiter.api.Assertions.*;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import com.shopsphere.payment.RazorpayService;

class RazorpayServiceTest {
    private HttpServer server;

    @BeforeEach
    void startProviderStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/payments/pay_test_123", exchange -> {
            byte[] response = """
                    {"order_id":"order_123","status":"captured","currency":"INR","method":"card","amount":12500}
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopProviderStub() {
        if (server != null) server.stop(0);
    }

    private String hmac(String secret, String value) throws Exception {
        Mac mac=Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
    }
    @Test void verifiesCheckoutSignature() throws Exception {
        RazorpayService service=new RazorpayService("rzp_test_key","test-secret","https://api.razorpay.com/v1","webhook-secret");
        String signature=hmac("test-secret","order_123|pay_123");
        assertTrue(service.verifySignature("order_123","pay_123",signature));
        assertFalse(service.verifySignature("order_123","pay_456",signature));
    }
    @Test void verifiesWebhookSignatureAgainstRawBody() throws Exception {
        RazorpayService service=new RazorpayService("rzp_test_key","test-secret","https://api.razorpay.com/v1","webhook-secret");
        String body="{\"event\":\"payment.captured\"}";
        assertTrue(service.verifyWebhookSignature(body,hmac("webhook-secret",body)));
        assertFalse(service.verifyWebhookSignature(body,"bad-signature"));
    }

    @Test void acceptsCapturedCardButRejectsWrongPaymentMethod() {
        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
        RazorpayService service = new RazorpayService("rzp_test_key", "test-secret", baseUrl, "webhook-secret");

        assertTrue(service.isCapturedPaymentForOrder("pay_test_123", "order_123", 12500, "card"));
        assertFalse(service.isCapturedPaymentForOrder("pay_test_123", "order_123", 12500, "upi"));
        assertFalse(service.isCapturedPaymentForOrder("pay_test_123", "order_123", 12501, "card"));
    }
}
