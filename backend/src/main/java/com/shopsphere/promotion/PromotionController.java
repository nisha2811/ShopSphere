package com.shopsphere.promotion;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/promotions")
public class PromotionController {
    private final PromotionService promotions;

    public PromotionController(PromotionService promotions) {
        this.promotions = promotions;
    }

    @GetMapping("/quote")
    public PromotionService.DiscountQuote quote(Authentication auth,
            @RequestParam(required = false) @Size(max = 40) String code,
            @RequestParam(defaultValue = "0") @Min(0) int points) {
        return promotions.quoteCart(auth.getName(), code, points);
    }
}
