package com.shopsphere.common;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/store-profile")
public class StoreProfileController {
    @Value("${app.store.legal-name:}")
    private String legalName;

    @Value("${app.store.gstin:}")
    private String gstin;

    @Value("${app.store.state-code:}")
    private String stateCode;

    @Value("${app.store.registered-address:}")
    private String registeredAddress;

    @Value("${app.store.support-email:}")
    private String supportEmail;

    @Value("${app.store.support-phone:}")
    private String supportPhone;

    @GetMapping
    public StoreProfile profile() {
        return new StoreProfile(legalName, gstin, stateCode, registeredAddress, supportEmail,
                supportPhone, false);
    }

    public record StoreProfile(
            String legalName,
            String gstin,
            String stateCode,
            String registeredAddress,
            String supportEmail,
            String supportPhone,
            boolean gstInvoiceReady) {}
}
