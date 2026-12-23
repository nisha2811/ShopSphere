package com.shopsphere.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

import com.shopsphere.audit.AuditLogRepository;
import com.shopsphere.cart.CartItemRepository;
import com.shopsphere.cart.CartRepository;
import com.shopsphere.payment.InventoryReservationService;
import com.shopsphere.payment.PaymentRepository;
import com.shopsphere.payment.PaymentStatus;
import com.shopsphere.notification.EmailNotificationOutbox;
import com.shopsphere.product.ProductRepository;
import com.shopsphere.promotion.PromotionService;
import com.shopsphere.user.User;
import com.shopsphere.user.UserRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class OrderServiceCancellationTest {
    @Test
    void cancellingCodOrderReleasesCouponAndRedeemedPoints() {
        UserRepository users = mock(UserRepository.class);
        CartRepository carts = mock(CartRepository.class);
        CartItemRepository cartItems = mock(CartItemRepository.class);
        ProductRepository products = mock(ProductRepository.class);
        OrderRepository orders = mock(OrderRepository.class);
        OrderItemRepository orderItems = mock(OrderItemRepository.class);
        PaymentRepository payments = mock(PaymentRepository.class);
        AuditLogRepository audit = mock(AuditLogRepository.class);
        InventoryReservationService reservations = mock(InventoryReservationService.class);
        PromotionService promotions = mock(PromotionService.class);

        UUID orderId = UUID.randomUUID();
        User customer = new User();
        customer.setId(UUID.randomUUID());
        customer.setEmail("customer@example.com");
        Order order = new Order();
        order.setId(orderId);
        order.setUser(customer);
        order.setPaymentMethod("COD");
        order.setStatus(OrderStatus.PLACED);
        order.setPaymentStatus(PaymentStatus.PENDING);

        when(orders.findById(orderId)).thenReturn(Optional.of(order));
        when(orders.save(order)).thenReturn(order);
        when(users.findByEmailIgnoreCase(customer.getEmail())).thenReturn(Optional.of(customer));
        when(payments.findByOrderIdForUpdate(orderId)).thenReturn(Optional.empty());
        when(orderItems.findByOrderId(orderId)).thenReturn(List.of());

        OrderService service = new OrderService(users, carts, cartItems, products, orders, orderItems,
                payments, audit, reservations, promotions, mock(EmailNotificationOutbox.class));

        Order cancelled = service.cancel(customer.getEmail(), orderId);

        assertEquals(OrderStatus.CANCELLED, cancelled.getStatus());
        verify(promotions).releaseForCancelledOrder(order);
    }
}
