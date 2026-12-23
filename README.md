# ShopSphere

A full-stack e-commerce application: React SPA on a Spring Boot / PostgreSQL backend, with JWT authentication, an admin panel, and a modular-monolith backend architecture.

## Tech stack

**Backend:** Java, Spring Boot 3.5, Spring Security, Spring Data JPA, PostgreSQL, Flyway (schema migrations), JWT (jjwt), BCrypt, Spring Mail, springdoc-openapi
**Frontend:** React 19, Redux Toolkit, React Router 7, Axios, Vite, Sonner (toasts)

## Features

- Email/password auth with email verification, access + refresh JWTs (refresh token in an httpOnly cookie, access token kept in memory — not localStorage), and forgot/reset password flows
- Role-based access control (CUSTOMER / ADMIN) enforced on the backend
- Product catalog with categories, product details, reviews
- Product search with category, brand, price-range and sort filters; product reviews require a delivered purchase
- Cart, wishlist, checkout with transactional order placement (server-side price/stock re-validation, inventory decrement, order snapshot pricing so historical totals never change), Razorpay card test checkout and cash on delivery
- Coupon and loyalty support: seeded `WELCOME10` offer, single-use per customer, and points earned after a delivered/paid order
- Manual carrier tracking, customer support tickets, and a five-day return request and refund workflow with admin review
- Order cancellation before shipping with stock restoration; paid-order refunds use the refund workflows
- Admin dashboard: manage products, orders, customers
- Audit logging of key actions (e.g. order placed)

## Getting started

### Prerequisites
- Java 21+, Maven
- Node.js 18+
- PostgreSQL running locally

### Local development

Use one project-root environment file for both the backend and frontend:

```bash
cp .env.example .env
# Edit .env: set a private JWT_SECRET and your local PostgreSQL credentials.
# To create local demo accounts, set SEED_DEMO_USERS=true and choose unique passwords.
```

Start PostgreSQL and create the database named by `DB_NAME`. Then start the backend:

```bash
cd backend
mvn spring-boot:run
```

Flyway applies migrations automatically. In another terminal, start the frontend:

```bash
cd frontend
npm install
npm run dev
```

The Vite dev server reads the root `.env` and proxies `/api` to the backend. The app runs at `http://localhost:5173`, the API at `http://localhost:8088`. Alternatively, from the project root, run `docker compose up --build`.
