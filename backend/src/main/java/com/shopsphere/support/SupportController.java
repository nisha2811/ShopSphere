package com.shopsphere.support;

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
@RequestMapping("/api/support")
public class SupportController {
    private final SupportService support;

    public SupportController(SupportService support) {
        this.support = support;
    }

    public record CreateTicketRequest(
            @NotBlank @Size(max = 160) String subject,
            @NotBlank @Size(max = 4000) String message) {}

    public record UpdateTicketRequest(
            @NotBlank String status,
            @Size(max = 4000) String reply) {}

    @PostMapping
    public Map<String, Object> create(Authentication auth, @Valid @RequestBody CreateTicketRequest request) {
        return support.create(auth.getName(), request.subject(), request.message());
    }

    @GetMapping
    public List<Map<String, Object>> mine(Authentication auth) {
        return support.mine(auth.getName());
    }

    @GetMapping("/admin")
    @PreAuthorize("hasRole('ADMIN')")
    public List<Map<String, Object>> all() {
        return support.all();
    }

    @PatchMapping("/admin/{ticketId}")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> update(@PathVariable UUID ticketId,
            @Valid @RequestBody UpdateTicketRequest request) {
        return support.update(ticketId, request.status(), request.reply());
    }
}
