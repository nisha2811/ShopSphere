package com.shopsphere.promotion;

import com.shopsphere.exception.ApiException;
import com.shopsphere.order.Order;
import com.shopsphere.order.OrderStatus;
import com.shopsphere.payment.PaymentStatus;
import com.shopsphere.user.User;
import com.shopsphere.user.UserRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PromotionService {
    private static final BigDecimal POINT_VALUE = new BigDecimal("0.10");

    private final JdbcTemplate jdbc;
    private final UserRepository users;

    public PromotionService(JdbcTemplate jdbc, UserRepository users) {
        this.jdbc = jdbc;
        this.users = users;
    }

    public record DiscountQuote(
            BigDecimal subtotal,
            BigDecimal couponDiscount,
            BigDecimal loyaltyDiscount,
            BigDecimal discount,
            BigDecimal tax,
            BigDecimal shipping,
            BigDecimal total,
            int pointsBalance,
            int pointsRedeemed) {}

    public DiscountQuote quoteCart(String email, String code, int points) {
        User user = users.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ApiException("User not found", HttpStatus.NOT_FOUND));
        BigDecimal subtotal = jdbc.queryForObject("""
                SELECT COALESCE(SUM(COALESCE(p.discount_price, p.price) * ci.quantity), 0)
                FROM carts c
                JOIN cart_items ci ON ci.cart_id = c.id
                JOIN products p ON p.id = ci.product_id
                WHERE c.user_id = ? AND p.active = true
                """, BigDecimal.class, user.getId());
        return calculate(user.getId(), subtotal == null ? BigDecimal.ZERO : subtotal, code, points, false);
    }

    @Transactional
    public DiscountQuote apply(String email, Order order, String code, int points) {
        User user = users.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ApiException("User not found", HttpStatus.NOT_FOUND));
        jdbc.queryForObject("SELECT id FROM users WHERE id = ? FOR UPDATE", UUID.class, user.getId());
        DiscountQuote quote = calculate(user.getId(), order.getSubtotal(), code, points, true);

        if (quote.couponDiscount().signum() > 0) {
            UUID couponId = couponId(code);
            try {
                jdbc.update("""
                        INSERT INTO coupon_redemptions (id, coupon_id, user_id, order_id, redeemed_at)
                        VALUES (?, ?, ?, ?, ?)
                        """, UUID.randomUUID(), couponId, user.getId(), order.getId(), now());
            } catch (org.springframework.dao.DuplicateKeyException exception) {
                throw new ApiException("This coupon has already been used on your account", HttpStatus.CONFLICT);
            }
            order.setCouponCode(code.trim().toUpperCase());
        }

        if (quote.pointsRedeemed() > 0) {
            jdbc.update("""
                    INSERT INTO loyalty_entries (id, user_id, order_id, entry_type, points, created_at)
                    VALUES (?, ?, ?, 'REDEEM', ?, ?)
                    """, UUID.randomUUID(), user.getId(), order.getId(), -quote.pointsRedeemed(), now());
            order.setLoyaltyPointsRedeemed(quote.pointsRedeemed());
        }
        return quote;
    }

    public int balance(String email) {
        User user = users.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ApiException("User not found", HttpStatus.NOT_FOUND));
        Integer points = jdbc.queryForObject(
                "SELECT COALESCE(SUM(points), 0) FROM loyalty_entries WHERE user_id = ?",
                Integer.class, user.getId());
        return Math.max(0, points == null ? 0 : points);
    }

    @Transactional
    public void releaseForCancelledOrder(Order order) {
        jdbc.update("DELETE FROM coupon_redemptions WHERE order_id = ?", order.getId());
        if (order.getLoyaltyPointsRedeemed() > 0) {
            jdbc.update("""
                    INSERT INTO loyalty_entries (id, user_id, order_id, entry_type, points, created_at)
                    VALUES (?, ?, ?, 'CANCEL_RESTORE', ?, ?)
                    ON CONFLICT (order_id, entry_type) DO NOTHING
                    """, UUID.randomUUID(), order.getUser().getId(), order.getId(),
                    order.getLoyaltyPointsRedeemed(), now());
        }
    }

    @Transactional
    public void awardForDeliveredOrder(Order order) {
        if (order.getStatus() != OrderStatus.DELIVERED || order.getPaymentStatus() != PaymentStatus.SUCCESS) return;
        int points = order.getTotal().divide(new BigDecimal("100"), 0, RoundingMode.DOWN).intValue();
        if (points <= 0) return;
        jdbc.update("""
                INSERT INTO loyalty_entries (id, user_id, order_id, entry_type, points, created_at)
                VALUES (?, ?, ?, 'EARN', ?, ?)
                ON CONFLICT (order_id, entry_type) DO NOTHING
                """, UUID.randomUUID(), order.getUser().getId(), order.getId(), points, now());
    }

    @Transactional
    public void reverseEarnedPoints(UUID orderId) {
        var earnings = jdbc.queryForList("""
                SELECT user_id, COALESCE(SUM(points), 0) AS points
                FROM loyalty_entries
                WHERE order_id = ? AND entry_type = 'EARN'
                GROUP BY user_id
                """, orderId);
        if (earnings.isEmpty()) return;
        Map<String, Object> earning = earnings.get(0);
        int points = ((Number) earning.get("points")).intValue();
        if (points > 0) {
            jdbc.update("""
                    INSERT INTO loyalty_entries (id, user_id, order_id, entry_type, points, created_at)
                    VALUES (?, ?, ?, 'RETURN_REVERSAL', ?, ?)
                    ON CONFLICT (order_id, entry_type) DO NOTHING
                    """, UUID.randomUUID(), earning.get("user_id"), orderId, -points, now());
        }
    }

    @Transactional
    public void restoreRedeemedPoints(UUID orderId) {
        Map<String, Object> order = jdbc.queryForMap("""
                SELECT user_id, loyalty_points_redeemed
                FROM orders
                WHERE id = ?
                """, orderId);
        int points = ((Number) order.get("loyalty_points_redeemed")).intValue();
        if (points <= 0) return;
        jdbc.update("""
                INSERT INTO loyalty_entries (id, user_id, order_id, entry_type, points, created_at)
                VALUES (?, ?, ?, 'RETURN_RESTORE', ?, ?)
                ON CONFLICT (order_id, entry_type) DO NOTHING
                """, UUID.randomUUID(), order.get("user_id"), orderId, points, now());
    }

    private DiscountQuote calculate(UUID userId, BigDecimal subtotal, String code,
            int requestedPoints, boolean lockCoupon) {
        if (requestedPoints < 0) {
            throw new ApiException("Points to redeem cannot be negative", HttpStatus.BAD_REQUEST);
        }
        int balance = balanceByUserId(userId);
        if (requestedPoints > balance) {
            throw new ApiException("You do not have enough loyalty points", HttpStatus.BAD_REQUEST);
        }

        BigDecimal couponDiscount = BigDecimal.ZERO;
        if (code != null && !code.isBlank()) {
            Map<String, Object> coupon = findCoupon(code, lockCoupon);
            boolean alreadyUsed = Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS (
                        SELECT 1 FROM coupon_redemptions WHERE coupon_id = ? AND user_id = ?
                    )
                    """, Boolean.class, coupon.get("id"), userId));
            if (alreadyUsed) {
                throw new ApiException("This coupon has already been used on your account",
                        HttpStatus.CONFLICT);
            }
            BigDecimal rate = (BigDecimal) coupon.get("discount_percent");
            BigDecimal cap = (BigDecimal) coupon.get("max_discount");
            couponDiscount = subtotal.multiply(rate).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP)
                    .min(cap).min(subtotal);
        }

        BigDecimal remaining = subtotal.subtract(couponDiscount).max(BigDecimal.ZERO);
        int pointsUsed = Math.min(requestedPoints,
                remaining.divide(POINT_VALUE, 0, RoundingMode.DOWN).intValue());
        BigDecimal loyaltyDiscount = POINT_VALUE.multiply(BigDecimal.valueOf(pointsUsed));
        BigDecimal discount = couponDiscount.add(loyaltyDiscount).min(subtotal);
        BigDecimal taxableSubtotal = subtotal.subtract(discount).max(BigDecimal.ZERO);
        BigDecimal tax = taxableSubtotal.multiply(new BigDecimal("0.05")).setScale(2, RoundingMode.HALF_UP);
        BigDecimal shipping = new BigDecimal("12.00");
        return new DiscountQuote(subtotal, couponDiscount, loyaltyDiscount, discount, tax,
                shipping, taxableSubtotal.add(tax).add(shipping), balance, pointsUsed);
    }

    private int balanceByUserId(UUID userId) {
        Integer points = jdbc.queryForObject(
                "SELECT COALESCE(SUM(points), 0) FROM loyalty_entries WHERE user_id = ?",
                Integer.class, userId);
        return Math.max(0, points == null ? 0 : points);
    }

    private UUID couponId(String code) {
        return jdbc.queryForObject("SELECT id FROM coupons WHERE code = ?", UUID.class,
                code.trim().toUpperCase());
    }

    private Map<String, Object> findCoupon(String code, boolean lock) {
        String query = """
                SELECT id, discount_percent, max_discount
                FROM coupons
                WHERE code = ? AND active = true AND valid_until > ?
                """ + (lock ? " FOR UPDATE" : "");
        try {
            return jdbc.queryForMap(query, code.trim().toUpperCase(), Timestamp.from(Instant.now()));
        } catch (org.springframework.dao.EmptyResultDataAccessException exception) {
            throw new ApiException("Coupon is invalid or expired", HttpStatus.BAD_REQUEST);
        }
    }

    private static Timestamp now() {
        return Timestamp.from(Instant.now());
    }
}
