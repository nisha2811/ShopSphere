
package com.shopsphere.promotion;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.verify;

import com.shopsphere.order.Order;
import com.shopsphere.order.OrderStatus;
import com.shopsphere.payment.PaymentStatus;
import com.shopsphere.user.User;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

class PromotionServiceDeliveryTest {

    @Test
    void loyaltyAwardUsesJdbcCompatibleTimestamp() {

        JdbcTemplate jdbc = org.mockito.Mockito.mock(JdbcTemplate.class);

        PromotionService service = new PromotionService(jdbc, null);

        User customer = new User();
        customer.setId(UUID.randomUUID());

        Order order = new Order();
        order.setId(UUID.randomUUID());
        order.setUser(customer);
        order.setStatus(OrderStatus.DELIVERED);
        order.setPaymentStatus(PaymentStatus.SUCCESS);
        order.setTotal(new BigDecimal("1250.00"));

        service.awardForDeliveredOrder(order);

        ArgumentCaptor<Object[]> parameters =
                ArgumentCaptor.forClass(Object[].class);

        verify(jdbc).update(
                contains("'EARN'"),
                parameters.capture()
        );

        // Verify that exactly five parameters are passed.
        assert parameters.getValue().length == 5;

        // Timestamp is the fifth parameter (index 4).
        assertInstanceOf(
                Timestamp.class,
                parameters.getValue()[4]
        );
    }
}
