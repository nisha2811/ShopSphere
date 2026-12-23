package com.shopsphere.order;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.shopsphere.exception.ApiException;

@RestController
@RequestMapping("/api/admin/orders")
@PreAuthorize("hasRole('ADMIN')")
public class ShippingController {
    private final OrderService orders;

    public ShippingController(OrderService orders) {
        this.orders = orders;
    }

    public record TrackingRequest(
            @NotBlank @Size(max = 100) String carrier,
            @NotBlank @Size(max = 150) String trackingNumber,
            @Size(max = 1000) String trackingUrl) {}

    @PatchMapping("/{orderId}/tracking")
    public Order tracking(@PathVariable UUID orderId, @Valid @RequestBody TrackingRequest request) {
        if (request.trackingUrl() != null && !request.trackingUrl().isBlank()) {
            try {
                URI uri = URI.create(request.trackingUrl().trim());
                if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
                    throw new IllegalArgumentException("Tracking URLs must use HTTPS");
                }
            } catch (IllegalArgumentException exception) {
                throw new ApiException("Enter a valid HTTPS tracking URL", HttpStatus.BAD_REQUEST);
            }
        }
        return orders.setShipmentDetails(orderId, request.carrier(), request.trackingNumber(),
                request.trackingUrl());
    }
}
