package com.shopsphere;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import com.shopsphere.payment.*;
import com.shopsphere.notification.EmailNotificationOutbox;

class PaymentOperationsServiceTest {
    @Test void rejectsRefundAboveCapturedAmountBeforeCallingProvider() {
        PaymentRepository payments=mock(PaymentRepository.class);
        RazorpayService razorpay=mock(RazorpayService.class);
        JdbcTemplate jdbc=mock(JdbcTemplate.class);
        UUID id=UUID.randomUUID();
        Payment payment=new Payment(); payment.setId(id); payment.setProvider("RAZORPAY");
        payment.setStatus(PaymentStatus.SUCCESS); payment.setProviderPaymentId("pay_test_123");
        payment.setAmount(new BigDecimal("100.00")); payment.setRefundAmount(BigDecimal.ZERO);
        when(payments.findByIdForUpdate(id)).thenReturn(Optional.of(payment));
        PaymentOperationsService service=new PaymentOperationsService(payments,razorpay,jdbc,
                mock(org.springframework.transaction.PlatformTransactionManager.class),
                mock(EmailNotificationOutbox.class));
        assertThrows(RuntimeException.class, () -> service.refund(id,new BigDecimal("100.01"),"test","refund-key-1"));
        verifyNoInteractions(razorpay);
    }
}
