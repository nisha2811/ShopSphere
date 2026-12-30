import React, { useEffect, useMemo, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { useSelector } from 'react-redux';
import api from '../api/http';
import {
  ShoppingBag,
  Heart,
  Check,
  RefreshCw,
  Star,
  Truck
} from 'lucide-react';
import { toast } from 'sonner';

const FALLBACK_IMAGE = '/products-lamp.svg';

function formatPrice(value) {
  return Number(value || 0).toLocaleString('en-IN', {
    maximumFractionDigits: 2
  });
}

function formatDeliveryDate(daysFromNow) {
  const date = new Date();
  date.setDate(date.getDate() + daysFromNow);

  return date.toLocaleDateString('en-IN', {
    day: 'numeric',
    month: 'short'
  });
}

export default function ProductDetails() {
  const { id } = useParams();
  const navigate = useNavigate();
  const user = useSelector((state) => state.auth.user);

  const [product, setProduct] = useState(null);
  const [quantity, setQuantity] = useState(1);
  const [productError, setProductError] = useState('');
  const [loading, setLoading] = useState(true);
  const [liked, setLiked] = useState(false);
  const [reviews, setReviews] = useState([]);
  const [reviewRating, setReviewRating] = useState(5);
  const [reviewComment, setReviewComment] = useState('');
  const [reviewing, setReviewing] = useState(false);
  const [wishlistLoading, setWishlistLoading] = useState(false);
  const [cartLoading, setCartLoading] = useState(false);

  useEffect(() => {
    let active = true;

    // Start each product at the top. The page itself remains naturally scrollable.
    window.scrollTo(0, 0);

    setLoading(true);
    setProduct(null);
    setProductError('');
    setReviews([]);
    setQuantity(1);
    setLiked(false);

    const loadProduct = async () => {
      try {
        const response = await api.get(`/products/${id}`);
        if (active) setProduct(response.data);
      } catch (error) {
        if (active) {
          setProductError(
            error.response?.data?.message || 'We could not find this product.'
          );
        }
      } finally {
        if (active) setLoading(false);
      }
    };

    const loadReviews = async () => {
      try {
        const response = await api.get(`/products/${id}/reviews`);
        if (active && Array.isArray(response.data)) {
          setReviews(response.data);
        }
      } catch {
        // Product details remain usable even if reviews cannot be loaded.
      }
    };

    const loadWishlist = async () => {
      if (!user) return;

      try {
        const response = await api.get('/wishlist');
        const items = Array.isArray(response.data) ? response.data : [];
        if (active) {
          setLiked(
            items.some((item) => String(item.product?.id) === String(id))
          );
        }
      } catch {
        // Wishlist state is optional and should not block the product page.
      }
    };

    loadProduct();
    loadReviews();
    loadWishlist();

    return () => {
      active = false;
    };
  }, [id, user]);

  const price = useMemo(() => {
    if (!product) return 0;

    const regularPrice = Number(product.price || 0);
    const discountPrice = Number(product.discountPrice);

    return product.discountPrice != null &&
      Number.isFinite(discountPrice) &&
      discountPrice >= 0 &&
      discountPrice < regularPrice
      ? discountPrice
      : regularPrice;
  }, [product]);

  const averageRating = useMemo(() => {
    if (!reviews.length) return 0;

    return reviews.reduce(
      (total, review) => total + Number(review.rating || 0),
      0
    ) / reviews.length;
  }, [reviews]);

  const goToLogin = () => {
    navigate('/login', {
      state: { from: `/products/${id}` }
    });
  };

  const addToCart = async () => {
    if (!user) {
      goToLogin();
      return;
    }

    if (!product || Number(product.stockQuantity) < 1) return;

    setCartLoading(true);
    try {
      await api.post('/cart/items', {
        productId: id,
        quantity
      });
      toast.success('Added to cart');
    } catch (error) {
      toast.error(
        error.response?.data?.message || 'Unable to add this product to cart.'
      );
    } finally {
      setCartLoading(false);
    }
  };

  const toggleWishlist = async () => {
    if (!user) {
      goToLogin();
      return;
    }

    setWishlistLoading(true);
    try {
      if (liked) {
        await api.delete(`/wishlist/${id}`);
      } else {
        await api.post(`/wishlist/${id}`);
      }

      setLiked((current) => !current);
      toast.success(liked ? 'Removed from wishlist' : 'Added to wishlist');
    } catch (error) {
      toast.error(
        error.response?.data?.message || 'Unable to update your wishlist.'
      );
    } finally {
      setWishlistLoading(false);
    }
  };

  const submitReview = async (event) => {
    event.preventDefault();

    if (!user) {
      goToLogin();
      return;
    }

    if (!reviewComment.trim()) {
      toast.error('Please write a short review before submitting.');
      return;
    }

    setReviewing(true);
    try {
      const response = await api.post(`/products/${id}/reviews`, {
        rating: reviewRating,
        comment: reviewComment.trim()
      });

      setReviews((current) => [response.data, ...current]);
      setReviewComment('');
      setReviewRating(5);
      toast.success('Thank you for rating this product.');
    } catch (error) {
      toast.error(
        error.response?.data?.message || 'Unable to submit your review.'
      );
    } finally {
      setReviewing(false);
    }
  };

  if (loading) {
    return (
      <div className="container product-detail-state" role="status">
        <span className="product-detail-spinner" />
        <p>Loading product details...</p>
      </div>
    );
  }

  if (productError || !product) {
    return (
      <div className="container product-detail-state">
        <h2>Unable to load product</h2>
        <p>{productError || 'This product is currently unavailable.'}</p>
        <button
          type="button"
          className="cta"
          onClick={() => window.location.reload()}
        >
          <RefreshCw size={16} />
          Try again
        </button>
      </div>
    );
  }

  const inStock = Number(product.stockQuantity) > 0;

  return (
    <div className="container product-detail-page">
      <section className="detail product-detail-main" aria-label="Product details">
        <div className="detail-img product-image-panel">
          <img
            src={product.imageUrl || FALLBACK_IMAGE}
            alt={product.name || 'ShopSphere product'}
            loading="eager"
            onError={(event) => {
              if (event.currentTarget.src !== window.location.origin + FALLBACK_IMAGE) {
                event.currentTarget.src = FALLBACK_IMAGE;
              }
            }}
          />
        </div>

        <div className="detail-info product-information">
          {product.brand && <span className="eyebrow">{product.brand}</span>}

          <h1>{product.name}</h1>

          {product.description && <p>{product.description}</p>}

          <div className="product-highlights">
            <span>
              <Truck size={16} />
              Expected delivery: {formatDeliveryDate(5)} – {formatDeliveryDate(7)}
            </span>
            <span>
              <Check size={16} />
              Carefully packed and quality checked
            </span>
          </div>

          <div className="rating-summary" aria-label={`${averageRating.toFixed(1)} out of 5 stars`}>
            <span className="stars" aria-hidden="true">
              {[1, 2, 3, 4, 5].map((star) => (
                <Star
                  key={star}
                  size={17}
                  fill={star <= Math.round(averageRating) ? 'currentColor' : 'none'}
                />
              ))}
            </span>
            <strong>{averageRating ? averageRating.toFixed(1) : 'New'}</strong>
            <span>
              {reviews.length} customer rating{reviews.length === 1 ? '' : 's'}
            </span>
          </div>

          <div className="price">₹{formatPrice(price)}</div>

          <div className={`stock ${inStock ? '' : 'out-of-stock'}`}>
            <Check size={16} />
            {inStock ? `${product.stockQuantity} in stock` : 'Out of stock'}
          </div>

          <div className="buy product-purchase-actions">
            <label className="quantity-control">
              <span className="sr-only">Quantity</span>
              <input
                type="number"
                min="1"
                max={Math.max(1, Number(product.stockQuantity) || 1)}
                value={quantity}
                disabled={!inStock}
                onChange={(event) => {
                  const next = Number.parseInt(event.target.value, 10);
                  if (!Number.isNaN(next)) {
                    setQuantity(
                      Math.min(
                        Math.max(1, Number(product.stockQuantity) || 1),
                        Math.max(1, next)
                      )
                    );
                  }
                }}
              />
            </label>

            <button
              type="button"
              className="cta big"
              disabled={!inStock || cartLoading}
              onClick={addToCart}
            >
              <ShoppingBag size={18} />
              {cartLoading ? 'Adding...' : 'Add to cart'}
            </button>

            <button
              type="button"
              className={`icon large ${liked ? 'liked' : ''}`}
              title={liked ? 'Remove from wishlist' : 'Add to wishlist'}
              aria-label={liked ? 'Remove from wishlist' : 'Add to wishlist'}
              aria-pressed={liked}
              disabled={wishlistLoading}
              onClick={toggleWishlist}
            >
              <Heart fill={liked ? 'currentColor' : 'none'} />
            </button>
          </div>
        </div>
      </section>

      <section className="review-section product-reviews" aria-labelledby="product-reviews-heading">
        <div className="section-title">
          <div>
            <span className="eyebrow">CUSTOMER FEEDBACK</span>
            <h2 id="product-reviews-heading">Customer ratings & reviews</h2>
          </div>
          <span className="muted">Share your experience</span>
        </div>

        <form className="review-form" onSubmit={submitReview}>
          <div className="review-stars-input" aria-label="Choose a rating">
            <span className="review-rating-label">Your rating</span>
            {[1, 2, 3, 4, 5].map((star) => (
              <button
                type="button"
                key={star}
                className="star-button"
                onClick={() => setReviewRating(star)}
                title={`${star} star${star === 1 ? '' : 's'}`}
                aria-label={`Rate ${star} out of 5`}
                aria-pressed={star <= reviewRating}
              >
                <Star
                  size={20}
                  fill={star <= reviewRating ? 'currentColor' : 'none'}
                />
              </button>
            ))}
          </div>

          <textarea
            value={reviewComment}
            onChange={(event) => setReviewComment(event.target.value)}
            placeholder={
              user
                ? 'Tell other shoppers what you think...'
                : 'Sign in to leave a rating'
            }
            disabled={!user || reviewing}
            maxLength={2000}
            rows={4}
          />

          <div className="review-form-footer">
            <span className="review-character-count">
              {reviewComment.length}/2000
            </span>

            {user ? (
              <button
                type="submit"
                className="cta"
                disabled={reviewing || !reviewComment.trim()}
              >
                {reviewing ? 'Submitting...' : 'Submit rating and review'}
              </button>
            ) : (
              <button
                type="button"
                className="cta"
                onClick={goToLogin}
              >
                Sign in to rate
              </button>
            )}
          </div>
        </form>

        <div className="review-list">
          {reviews.length ? (
            reviews.map((review) => (
              <article className="review" key={review.id}>
                <div className="stars" aria-label={`${review.rating} out of 5 stars`}>
                  {[1, 2, 3, 4, 5].map((star) => (
                    <Star
                      key={star}
                      size={14}
                      fill={star <= Number(review.rating) ? 'currentColor' : 'none'}
                    />
                  ))}
                </div>
                <p>{review.comment || 'A great choice.'}</p>
                <small>
                  {review.verifiedPurchase ? 'Verified purchase' : 'Customer review'}
                </small>
              </article>
            ))
          ) : (
            <p className="muted no-reviews">
              No ratings yet. Be the first to review this product.
            </p>
          )}
        </div>
      </section>
    </div>
  );
}
