package com.shopsphere.review;

import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.shopsphere.exception.ApiException;
import com.shopsphere.product.ProductRepository;
import com.shopsphere.order.OrderRepository;
import java.time.Instant;
import com.shopsphere.user.User;
import com.shopsphere.user.UserRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/api/products/{productId}/reviews")
public class ReviewController
{
    final ReviewRepository reviews;
    final UserRepository users;
    final ProductRepository products;
    final OrderRepository orders;

    public ReviewController(ReviewRepository r, UserRepository u, ProductRepository p, OrderRepository o)
    {
        reviews = r;
        users = u;
        products = p;
        orders = o;
    }

    @GetMapping
    List<ReviewResponse> list(@PathVariable UUID productId)
    {
        return reviews.findByProductIdOrderByCreatedAtDesc(productId).stream()
                .map(review -> response(review, orders.hasDeliveredProductPurchase(
                        review.getUser().getId(), productId)))
                .toList();
    }

    @PostMapping
    @PreAuthorize("isAuthenticated()")
    ReviewResponse add(Authentication a, @PathVariable UUID productId, @Valid @RequestBody ReviewRequest x)
    {
        User u = users.findByEmailIgnoreCase(a.getName()).orElseThrow();
        if (!orders.hasDeliveredProductPurchase(u.getId(), productId)) {
            throw new ApiException("Only customers who received this product can review it",
                    HttpStatus.FORBIDDEN);
        }
        if (reviews.existsByUserIdAndProductId(u.getId(), productId))
        {
            throw new ApiException("You already reviewed this product", HttpStatus.CONFLICT);
        }
        var product = products.findById(productId)
                .orElseThrow(() -> new ApiException("Product not found", HttpStatus.NOT_FOUND));
        Review r = new Review();
        r.setUser(u);
        r.setProduct(product);
        r.setRating(x.rating());
        r.setComment(x.comment());
        return response(reviews.save(r), true);
    }

    private ReviewResponse response(Review review, boolean verifiedPurchase)
    {
        return new ReviewResponse(review.getId(), review.getRating(), review.getComment(),
                review.getCreatedAt(), verifiedPurchase);
    }

    record ReviewResponse(UUID id, int rating, String comment, Instant createdAt, boolean verifiedPurchase) {}

    record ReviewRequest(@Min(1) @Max(5) int rating, @Size(max = 1000) String comment) {}
}
