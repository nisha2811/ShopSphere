package com.shopsphere.payment;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.shopsphere.order.Order;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "payments")
@Getter
@Setter
@NoArgsConstructor
public class Payment {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @JsonIgnore
    @OneToOne(optional = false)
    private Order order;

    @Enumerated(EnumType.STRING)
    private PaymentStatus status;

    private BigDecimal amount;
    @Column(nullable = false, length = 30)
    private String provider = "RAZORPAY";
    @Column(length = 100)
    private String providerOrderId;
    @Column(length = 100)
    private String providerPaymentId;
    @Column(length = 30)
    private String paymentMethod;
    private Instant updatedAt;
    @Column(precision = 12, scale = 2, nullable = false)
    private BigDecimal refundAmount = BigDecimal.ZERO;
    @Column(length = 500)
    private String failureReason;
    private Instant createdAt = Instant.now();
}
