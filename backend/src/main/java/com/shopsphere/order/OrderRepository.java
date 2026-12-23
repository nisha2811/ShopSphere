package com.shopsphere.order;

import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.*;

public interface OrderRepository extends JpaRepository<Order,UUID>
{
    List<Order> findByUserIdOrderByCreatedAtDesc(UUID id);

    long countByStatus(OrderStatus s);

    java.util.Optional<Order> findByUserIdAndCheckoutIdempotencyKey(UUID userId, String key);

    java.util.List<Order> findByPaymentMethodAndPaymentStatusAndExpiresAtBefore(String method, com.shopsphere.payment.PaymentStatus status, java.time.Instant time);

    @Query("""
            select case when count(o) > 0 then true else false end
            from Order o join o.items i
            where o.user.id = :userId and i.product.id = :productId
              and o.status = com.shopsphere.order.OrderStatus.DELIVERED
            """)
    boolean hasDeliveredProductPurchase(@Param("userId") UUID userId, @Param("productId") UUID productId);
}
