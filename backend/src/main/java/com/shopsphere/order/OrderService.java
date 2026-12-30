package com.shopsphere.order;

import com.shopsphere.audit.AuditLog;
import com.shopsphere.audit.AuditLogRepository;
import com.shopsphere.cart.*;
import com.shopsphere.exception.ApiException;
import com.shopsphere.payment.*;
import com.shopsphere.promotion.PromotionService;
import com.shopsphere.product.*;
import com.shopsphere.user.*;
import com.shopsphere.notification.EmailNotificationOutbox;
import com.shopsphere.notification.InAppNotificationService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderService {
    private static final BigDecimal SHIPPING_FEE = new BigDecimal("12.00");
    private static final BigDecimal TAX_RATE = new BigDecimal("0.05");

    private final UserRepository users;
    private final CartRepository carts;
    private final CartItemRepository cartItems;
    private final ProductRepository products;
    private final OrderRepository orders;
    private final OrderItemRepository orderItems;
    private final PaymentRepository payments;
    private final AuditLogRepository audit;
    private final com.shopsphere.payment.InventoryReservationService reservations;
    private final PromotionService promotions;
    private final EmailNotificationOutbox notifications;
    private final InAppNotificationService inAppNotifications;

    public OrderService(UserRepository users, CartRepository carts, CartItemRepository cartItems,
                        ProductRepository products, OrderRepository orders, OrderItemRepository orderItems,
                        PaymentRepository payments, AuditLogRepository audit,
                        com.shopsphere.payment.InventoryReservationService reservations, PromotionService promotions,
                        EmailNotificationOutbox notifications) {
        this(users, carts, cartItems, products, orders, orderItems, payments, audit, reservations,
                promotions, notifications, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public OrderService(UserRepository users, CartRepository carts, CartItemRepository cartItems,
                        ProductRepository products, OrderRepository orders, OrderItemRepository orderItems,
                        PaymentRepository payments, AuditLogRepository audit,
                        com.shopsphere.payment.InventoryReservationService reservations, PromotionService promotions,
                        EmailNotificationOutbox notifications, InAppNotificationService inAppNotifications) {
        this.users = users;
        this.carts = carts;
        this.cartItems = cartItems;
        this.products = products;
        this.orders = orders;
        this.orderItems = orderItems;
        this.payments = payments;
        this.audit = audit;
        this.reservations = reservations;
        this.promotions = promotions;
        this.notifications = notifications;
        this.inAppNotifications = inAppNotifications;
    }

    private User user(String email) {
        return users.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ApiException("User not found", HttpStatus.NOT_FOUND));
    }

    @Transactional
    public Order placeCod(String email, String address, String couponCode, int points, String idempotencyKey) {
        Order existing = existingCheckout(email, idempotencyKey, "COD");
        if (existing != null) return existing;
        Order order = createOrder(email, address, "COD", couponCode, points, idempotencyKey);
        decrementStock(order);
        clearOrderedCartItems(order);
        return order;
    }

    @Transactional
    public Order createPendingCardOrder(String email, String address, String couponCode, int points,
                                        String idempotencyKey) {
        Order existing = existingCheckout(email, idempotencyKey, "CARD");
        if (existing != null) return existing;
        Order order = createOrder(email, address, "CARD", couponCode, points, idempotencyKey);
        order.setExpiresAt(Instant.now().plusSeconds(15 * 60));
        orders.save(order);
        reservations.reserve(order.getId(), order.getExpiresAt());
        return order;
    }

    private Order existingCheckout(String email, String idempotencyKey, String method) {
        User customer = user(email);
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 100)
            throw new ApiException("A valid idempotency key is required", HttpStatus.BAD_REQUEST);
        Order existing = orders.findByUserIdAndCheckoutIdempotencyKey(customer.getId(), idempotencyKey).orElse(null);
        if (existing != null) {
            if (!method.equals(existing.getPaymentMethod())) {
                throw new ApiException("This checkout key was already used for a different payment method",
                        HttpStatus.CONFLICT);
            }
        }
        return existing;
    }

    private Order createOrder(String email, String address, String method, String couponCode,
                              int points, String idempotencyKey) {
        User customer = user(email);
        Cart cart = carts.findByUserId(customer.getId())
                .orElseThrow(() -> new ApiException("Cart is empty", HttpStatus.BAD_REQUEST));
        List<CartItem> items = cartItems.findByCartId(cart.getId());
        if (items.isEmpty()) throw new ApiException("Cart is empty", HttpStatus.BAD_REQUEST);

        BigDecimal subtotal = BigDecimal.ZERO;
        for (CartItem item : items) {
            Product product = products.findById(item.getProduct().getId())
                    .orElseThrow(() -> new ApiException("Product not found", HttpStatus.NOT_FOUND));
            if (!product.isActive() || product.getStockQuantity() < item.getQuantity()) {
                throw new ApiException("Insufficient stock for " + product.getName(), HttpStatus.CONFLICT);
            }
            subtotal = subtotal.add(price(product).multiply(BigDecimal.valueOf(item.getQuantity())));
        }

        Order order = new Order();
        order.setUser(customer);
        order.setShippingAddress(address);
        order.setPaymentMethod(method);
        order.setCheckoutIdempotencyKey(idempotencyKey);
        order.setSubtotal(subtotal);
        order.setDiscount(BigDecimal.ZERO);
        order.setTax(BigDecimal.ZERO);
        order.setShippingCost(SHIPPING_FEE);
        order.setTotal(subtotal.add(SHIPPING_FEE));
        order.setPaymentStatus(PaymentStatus.PENDING);
        order = orders.save(order);

        PromotionService.DiscountQuote quote = promotions.apply(email, order, couponCode, points);
        order.setDiscount(quote.discount());
        order.setCouponCode(couponCode == null || couponCode.isBlank() ? null : couponCode.trim().toUpperCase());
        order.setLoyaltyPointsRedeemed(quote.pointsRedeemed());
        order.setTax(quote.tax());
        order.setShippingCost(quote.shipping());
        order.setTotal(quote.total());
        order = orders.save(order);

        for (CartItem cartItem : items) {
            Product product = products.findById(cartItem.getProduct().getId()).orElseThrow();
            OrderItem item = new OrderItem();
            item.setOrder(order);
            item.setProduct(product);
            item.setQuantity(cartItem.getQuantity());
            item.setUnitPrice(price(product));
            orderItems.save(item);
        }

        Payment payment = new Payment();
        payment.setOrder(order);
        payment.setAmount(order.getTotal());
        payment.setStatus(PaymentStatus.PENDING);
        payment.setProvider(isRazorpayMethod(method) ? "RAZORPAY" : "CASH_ON_DELIVERY");
        payment.setPaymentMethod(method);
        payments.save(payment);

        AuditLog log = new AuditLog();
        log.setUser(customer);
        log.setAction("ORDER_CREATED");
        log.setEntityType("ORDER");
        log.setEntityId(order.getId().toString());
        log.setDescription(method + " order created; payment pending");
        audit.save(log);
        if (inAppNotifications != null)
        {
            inAppNotifications.orderPlaced(order);
        }
        return order;
    }

    @Transactional
    public void attachRazorpayOrder(UUID orderId, String razorpayOrderId) {
        Payment payment = payments.findByOrderIdForUpdate(orderId)
                .orElseThrow(() -> new ApiException("Payment not found", HttpStatus.NOT_FOUND));
        if (payment.getStatus() != PaymentStatus.PENDING) {
            throw new ApiException("Payment is not pending", HttpStatus.CONFLICT);
        }
        payment.setProviderOrderId(razorpayOrderId);
        payment.setUpdatedAt(Instant.now());
        payments.save(payment);
    }

    @Transactional
    public Order completeRazorpayPayment(String email, UUID orderId, String razorpayOrderId,
                                         String razorpayPaymentId) {
        Order order = orders.findById(orderId)
                .orElseThrow(() -> new ApiException("Order not found", HttpStatus.NOT_FOUND));
        if (!order.getUser().getEmail().equalsIgnoreCase(email)) {
            throw new ApiException("Forbidden", HttpStatus.FORBIDDEN);
        }
        Payment payment = payments.findByOrderIdForUpdate(orderId)
                .orElseThrow(() -> new ApiException("Payment not found", HttpStatus.NOT_FOUND));

        if (payment.getStatus() == PaymentStatus.SUCCESS) {
            if (razorpayPaymentId.equals(payment.getProviderPaymentId())) return order;
            throw new ApiException("Order is already paid", HttpStatus.CONFLICT);
        }
        if (order.getStatus() == OrderStatus.CANCELLED) {
            throw new ApiException("This order was cancelled. Contact support if your payment was captured.",
                    HttpStatus.CONFLICT);
        }
        if (!isRazorpayMethod(order.getPaymentMethod())
                || !razorpayOrderId.equals(payment.getProviderOrderId())
                || payment.getStatus() != PaymentStatus.PENDING) {
            throw new ApiException("Payment does not match this order", HttpStatus.CONFLICT);
        }

        reservations.consume(orderId);

        payment.setStatus(PaymentStatus.SUCCESS);
        payment.setProviderPaymentId(razorpayPaymentId);
        payment.setUpdatedAt(Instant.now());
        payments.save(payment);

        order.setPaymentStatus(PaymentStatus.SUCCESS);
        order.setStatus(OrderStatus.PLACED);
        order.setUpdatedAt(Instant.now());
        Order saved = orders.save(order);
        clearOrderedCartItems(order);
        AuditLog log = new AuditLog();
        log.setUser(order.getUser());
        log.setAction("PAYMENT_CAPTURED");
        log.setEntityType("ORDER");
        log.setEntityId(orderId.toString());
        log.setDescription("Razorpay payment captured: " + razorpayPaymentId);
        audit.save(log);
        return saved;
    }

    @Transactional
    public Order completeRazorpayPaymentBySystem(UUID orderId, String razorpayOrderId, String razorpayPaymentId) {
        Order order = orders.findById(orderId).orElseThrow(() -> new ApiException("Order not found", HttpStatus.NOT_FOUND));
        return completeRazorpayPayment(order.getUser().getEmail(), orderId, razorpayOrderId, razorpayPaymentId);
    }

    @Transactional
    public Payment markCapturedNeedsRefund(UUID orderId, String razorpayOrderId, String razorpayPaymentId) {
        Order order = orders.findById(orderId).orElseThrow(() -> new ApiException("Order not found", HttpStatus.NOT_FOUND));
        Payment payment = payments.findByOrderIdForUpdate(orderId).orElseThrow(() -> new ApiException("Payment not found", HttpStatus.NOT_FOUND));
        if (!OrderStatus.CANCELLED.equals(order.getStatus()) || !razorpayOrderId.equals(payment.getProviderOrderId()))
            throw new ApiException("Late-capture refund path is only valid for a cancelled matching order", HttpStatus.CONFLICT);
        if (payment.getProviderPaymentId() != null && !payment.getProviderPaymentId().equals(razorpayPaymentId))
            throw new ApiException("A different payment is already associated with this order", HttpStatus.CONFLICT);
        payment.setProviderPaymentId(razorpayPaymentId);
        payment.setStatus(PaymentStatus.SUCCESS);
        payment.setFailureReason("Payment captured after order cancellation; automatic refund requested");
        payment.setUpdatedAt(Instant.now());
        payments.save(payment);
        order.setPaymentStatus(PaymentStatus.SUCCESS); order.setUpdatedAt(Instant.now()); orders.save(order);
        return payment;
    }

    @Transactional
    public void failRazorpayPaymentBySystem(UUID orderId, String razorpayPaymentId) {
        Payment payment = payments.findByOrderIdForUpdate(orderId).orElse(null);
        if (payment == null || payment.getStatus() != PaymentStatus.PENDING) return;
        if (payment.getProviderPaymentId() != null && !payment.getProviderPaymentId().equals(razorpayPaymentId)) return;
        // A failed attempt is not necessarily a failed order: Razorpay can allow another attempt.
        payment.setFailureReason("A Razorpay payment attempt failed; checkout remains retryable until expiry");
        payment.setUpdatedAt(Instant.now());
        payments.save(payment);
    }

    @Transactional
    public void expirePendingRazorpayOrders() {
        Instant now = Instant.now();
        List<Order> expired = new java.util.ArrayList<>(orders.findByPaymentMethodAndPaymentStatusAndExpiresAtBefore(
                "CARD", PaymentStatus.PENDING, now));
        expired.addAll(orders.findByPaymentMethodAndPaymentStatusAndExpiresAtBefore(
                "UPI", PaymentStatus.PENDING, now));
        for (Order order : expired) {
            Payment payment = payments.findByOrderIdForUpdate(order.getId()).orElse(null);
            if (payment != null && payment.getStatus() == PaymentStatus.PENDING) {
                reservations.release(order.getId());
                payment.setStatus(PaymentStatus.FAILED); payment.setFailureReason("Checkout expired"); payment.setUpdatedAt(Instant.now()); payments.save(payment);
                order.setPaymentStatus(PaymentStatus.FAILED); order.setStatus(OrderStatus.CANCELLED); order.setUpdatedAt(Instant.now()); orders.save(order);
                promotions.releaseForCancelledOrder(order);
            }
        }
    }

    @Transactional
    public void markCodCollected(UUID orderId, User admin) {
        Order order = orders.findById(orderId).orElseThrow(() -> new ApiException("Order not found", HttpStatus.NOT_FOUND));
        if (!"COD".equals(order.getPaymentMethod()) || order.getStatus() != OrderStatus.DELIVERED)
            throw new ApiException("Only delivered COD orders can be marked collected", HttpStatus.CONFLICT);
        if (order.isCodCollected()) return;
        order.setCodCollected(true); order.setCodCollectedAt(Instant.now()); order.setPaymentStatus(PaymentStatus.SUCCESS); order.setUpdatedAt(Instant.now()); orders.save(order);
        Payment payment = payments.findByOrderIdForUpdate(orderId).orElse(null);
        if (payment != null) { payment.setStatus(PaymentStatus.SUCCESS); payment.setUpdatedAt(Instant.now()); payments.save(payment); }
        promotions.awardForDeliveredOrder(order);
        AuditLog log = new AuditLog(); log.setUser(admin); log.setAction("COD_COLLECTED"); log.setEntityType("ORDER"); log.setEntityId(orderId.toString()); log.setDescription("Cash collected on delivery"); audit.save(log);
    }

    @Transactional
    public void markRazorpayOrderFailed(UUID orderId) {
        Payment payment = payments.findByOrderIdForUpdate(orderId).orElse(null);
        if (payment == null || payment.getStatus() != PaymentStatus.PENDING) return;
        reservations.release(orderId);
        payment.setStatus(PaymentStatus.FAILED);
        payment.setFailureReason("Razorpay order creation failed");
        payment.setUpdatedAt(Instant.now());
        payments.save(payment);
        Order order = payment.getOrder();
        order.setPaymentStatus(PaymentStatus.FAILED);
        order.setStatus(OrderStatus.CANCELLED);
        order.setUpdatedAt(Instant.now());
        orders.save(order);
        promotions.releaseForCancelledOrder(order);
    }

    private void decrementStock(Order order) {
        reservations.decrementAvailableStock(order.getId());
    }

    private void clearOrderedCartItems(Order order) {
        Cart cart = carts.findByUserId(order.getUser().getId()).orElse(null);
        if (cart == null) return;
        List<UUID> orderedProductIds = orderItems.findByOrderId(order.getId()).stream()
                .map(item -> item.getProduct().getId()).toList();
        List<CartItem> current = cartItems.findByCartId(cart.getId());
        cartItems.deleteAll(current.stream()
                .filter(item -> orderedProductIds.contains(item.getProduct().getId())).toList());
    }

    public List<Order> mine(String email) {
        return orders.findByUserIdOrderByCreatedAtDesc(user(email).getId());
    }

    public Order get(String email, UUID id) {
        Order order = orders.findById(id)
                .orElseThrow(() -> new ApiException("Order not found", HttpStatus.NOT_FOUND));
        if (!order.getUser().getEmail().equalsIgnoreCase(email)
                && !user(email).getRole().equals("ADMIN")) {
            throw new ApiException("Forbidden", HttpStatus.FORBIDDEN);
        }
        return order;
    }

    @Transactional
    public Order cancel(String email, UUID id) {
        Order order = get(email, id);
        if (order.getPaymentStatus() == PaymentStatus.SUCCESS) {
            throw new ApiException("Paid orders require a refund before cancellation", HttpStatus.CONFLICT);
        }
        if (!(order.getStatus() == OrderStatus.PLACED || order.getStatus() == OrderStatus.CONFIRMED
                || order.getStatus() == OrderStatus.PROCESSING)) {
            throw new ApiException("Order cannot be cancelled at this stage", HttpStatus.BAD_REQUEST);
        }
        if (isRazorpayMethod(order.getPaymentMethod())) {
            reservations.release(id);
            if (order.getPaymentStatus() == PaymentStatus.REFUNDED) {
                for (OrderItem item : orderItems.findByOrderId(id)) {
                    Product product = products.findById(item.getProduct().getId()).orElseThrow();
                    product.setStockQuantity(product.getStockQuantity() + item.getQuantity());
                    products.save(product);
                }
            }
            Payment pendingPayment = payments.findByOrderIdForUpdate(id).orElse(null);
            if (pendingPayment != null && pendingPayment.getStatus() == PaymentStatus.PENDING) {
                pendingPayment.setStatus(PaymentStatus.FAILED);
                pendingPayment.setFailureReason("Customer cancelled checkout");
                pendingPayment.setUpdatedAt(Instant.now());
                payments.save(pendingPayment);
            }
            if (order.getPaymentStatus() != PaymentStatus.REFUNDED) order.setPaymentStatus(PaymentStatus.FAILED);
        }
        if ("COD".equals(order.getPaymentMethod())) {
            Payment pendingPayment = payments.findByOrderIdForUpdate(id).orElse(null);
            if (pendingPayment != null && pendingPayment.getStatus() == PaymentStatus.PENDING) {
                pendingPayment.setStatus(PaymentStatus.FAILED);
                pendingPayment.setUpdatedAt(Instant.now());
                payments.save(pendingPayment);
            }
            for (OrderItem item : orderItems.findByOrderId(id)) {
                Product product = item.getProduct();
                product.setStockQuantity(product.getStockQuantity() + item.getQuantity());
                products.save(product);
            }
        }
        promotions.releaseForCancelledOrder(order);
        order.setStatus(OrderStatus.CANCELLED);
        order.setUpdatedAt(Instant.now());
        Order saved = orders.save(order);
        AuditLog log = new AuditLog(); log.setUser(user(email)); log.setAction("ORDER_CANCELLED"); log.setEntityType("ORDER"); log.setEntityId(id.toString()); log.setDescription("Order cancelled; pending payment/reservation reconciled"); audit.save(log);
        return saved;
    }

    @Transactional
    public Order status(UUID id, OrderStatus next, User admin) {
        if (next == OrderStatus.CANCELLED) return cancel(admin.getEmail(), id);
        Order order = orders.findById(id).orElseThrow();
        if (!allowed(order.getStatus(), next)) {
            throw new ApiException("Invalid order status transition", HttpStatus.BAD_REQUEST);
        }
        order.setStatus(next);
        order.setUpdatedAt(Instant.now());
        if (next == OrderStatus.DELIVERED) {
            order.setDeliveredAt(Instant.now());
        }
        Order saved = orders.save(order);
        if (inAppNotifications != null)
        {
            inAppNotifications.orderStatusChanged(saved);
        }
        if (next == OrderStatus.SHIPPED
                || next == OrderStatus.OUT_FOR_DELIVERY
                || next == OrderStatus.DELIVERED) {
            notifications.orderStatusChanged(saved);
        }
        if (next == OrderStatus.DELIVERED) {
            promotions.awardForDeliveredOrder(saved);
        }
        AuditLog log = new AuditLog();
        log.setUser(admin);
        log.setAction("ORDER_STATUS_CHANGED");
        log.setEntityType("ORDER");
        log.setEntityId(id.toString());
        log.setDescription(next.name());
        audit.save(log);
        return saved;
    }

    @Transactional
    public Order setShipmentDetails(UUID id, String carrier, String trackingNumber, String trackingUrl) {
        Order order = orders.findById(id)
                .orElseThrow(() -> new ApiException("Order not found", HttpStatus.NOT_FOUND));
        if (order.getStatus() != OrderStatus.PROCESSING
                && order.getStatus() != OrderStatus.SHIPPED
                && order.getStatus() != OrderStatus.OUT_FOR_DELIVERY) {
            throw new ApiException("Tracking details can only be set while an order is being fulfilled",
                    HttpStatus.CONFLICT);
        }
        order.setShippingCarrier(carrier.trim());
        order.setTrackingNumber(trackingNumber.trim());
        order.setTrackingUrl(trackingUrl == null || trackingUrl.isBlank() ? null : trackingUrl.trim());
        order.setUpdatedAt(Instant.now());
        return orders.save(order);
    }

    private boolean allowed(OrderStatus current, OrderStatus next) {
        return switch (current) {
            case PLACED -> next == OrderStatus.CONFIRMED || next == OrderStatus.CANCELLED;
            case CONFIRMED -> next == OrderStatus.PROCESSING || next == OrderStatus.CANCELLED;
            case PROCESSING -> next == OrderStatus.SHIPPED || next == OrderStatus.CANCELLED;
            case SHIPPED -> next == OrderStatus.OUT_FOR_DELIVERY;
            case OUT_FOR_DELIVERY -> next == OrderStatus.DELIVERED;
            default -> false;
        };
    }

    private BigDecimal price(Product product) {
        return product.getDiscountPrice() != null
                && product.getDiscountPrice().compareTo(product.getPrice()) < 0
                ? product.getDiscountPrice() : product.getPrice();
    }

    private boolean isRazorpayMethod(String method) {
        return "CARD".equals(method) || "UPI".equals(method);
    }
}
