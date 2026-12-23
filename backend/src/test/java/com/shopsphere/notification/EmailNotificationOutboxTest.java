package com.shopsphere.notification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.shopsphere.auth.EmailService;
import com.shopsphere.order.Order;
import com.shopsphere.order.OrderStatus;
import com.shopsphere.user.User;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

class EmailNotificationOutboxTest
{
    @Test
    void shippedOrderQueuesTrackingInformationWithAnIdempotentEventKey()
    {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        EmailNotificationOutbox outbox = new EmailNotificationOutbox(
                jdbc, mock(EmailService.class), mock(PlatformTransactionManager.class));
        UUID orderId = UUID.randomUUID();
        User customer = new User();
        customer.setEmail("customer@example.com");
        Order order = new Order();
        order.setId(orderId);
        order.setUser(customer);
        order.setStatus(OrderStatus.SHIPPED);
        order.setTotal(new BigDecimal("125.00"));
        order.setShippingCarrier("Parcel Co");
        order.setTrackingNumber("TRACK-123");
        order.setTrackingUrl("https://carrier.example/track/TRACK-123");

        outbox.orderStatusChanged(order);

        ArgumentCaptor<Object[]> parameters = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).update(contains("ON CONFLICT (event_key) DO NOTHING"), parameters.capture());
        Object[] values = parameters.getValue();
        assertEquals("order:" + orderId + ":SHIPPED", values[1]);
        assertEquals(customer.getEmail(), values[2]);
        assertTrue(((String) values[6]).contains("Tracking number: TRACK-123"));
        assertTrue(((String) values[6]).contains("https://carrier.example/track/TRACK-123"));
    }

    @Test
    void untrackedOrderStatusesDoNotQueueCustomerEmail()
    {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        EmailNotificationOutbox outbox = new EmailNotificationOutbox(
                jdbc, mock(EmailService.class), mock(PlatformTransactionManager.class));
        Order order = new Order();
        order.setId(UUID.randomUUID());
        order.setStatus(OrderStatus.PROCESSING);

        outbox.orderStatusChanged(order);

        verifyNoInteractions(jdbc);
    }
}
