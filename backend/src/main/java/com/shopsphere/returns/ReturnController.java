package com.shopsphere.returns;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class ReturnController {
    private final ReturnService returns;

    public ReturnController(ReturnService returns) {
        this.returns = returns;
    }

    public record CreateReturnRequest(
            @NotBlank @Size(max = 1000) String reason,
            @Size(max = 1000) String note) {}

    public record DecisionRequest(
            @NotBlank String decision,
            @Size(max = 1000) String note) {}

    public record ManualRefundRequest(@NotBlank @Size(max = 150) String reference) {}

    @PostMapping("/orders/{orderId}/returns")
    public Map<String, Object> request(Authentication auth, @PathVariable UUID orderId,
            @Valid @RequestBody CreateReturnRequest request) {
        return returns.request(auth.getName(), orderId, request.reason(), request.note());
    }

    @GetMapping("/returns")
    public List<Map<String, Object>> mine(Authentication auth) {
        return returns.mine(auth.getName());
    }

    @GetMapping("/admin/returns")
    @PreAuthorize("hasRole('ADMIN')")
    public List<Map<String, Object>> all() {
        return returns.all();
    }

    @PatchMapping("/admin/returns/{requestId}")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> decide(@PathVariable UUID requestId,
            @Valid @RequestBody DecisionRequest request) {
        return returns.decide(requestId, request.decision(), request.note());
    }

    @PostMapping("/admin/returns/{requestId}/receive")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> receive(@PathVariable UUID requestId) {
        return returns.receiveAndRefund(requestId);
    }

    @PostMapping("/admin/returns/{requestId}/manual-refund")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> manualRefund(@PathVariable UUID requestId,
            @Valid @RequestBody ManualRefundRequest request) {
        return returns.recordManualRefund(requestId, request.reference());
    }
}
