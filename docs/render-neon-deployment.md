# Deploy ShopSphere to Render with Neon

This guide deploys the existing ShopSphere application without replacing its
React, Spring Boot, PostgreSQL, or Flyway architecture:

```text
Browser
  ├── Render Static Site: React/Vite frontend
  └── Render Web Service: Spring Boot API (Docker)
                                 └── Neon PostgreSQL
```

The frontend and API are separate Render services. The browser calls the API
over HTTPS using `VITE_API_URL`; the API connects to Neon using the PostgreSQL
JDBC driver. Flyway applies the checked-in migrations when the backend starts.
Render does not host the database in this setup.

> [!WARNING]
> Render Free and Neon Free are for prototypes, demonstrations, and small
> experiments—not a dependable production storefront. A free Render web
> service sleeps after inactivity, can take about a minute to wake, has an
> ephemeral filesystem, and can be restarted or suspended. Neon Free also has
> usage limits and no uptime SLA. Email delivery is especially constrained:
> Render Free blocks outbound SMTP on ports 25, 465, and 587. Do not accept
> real orders or depend on timely email, payment-webhook, or refund processing
> until you have tested and addressed these limitations.

## 1. Before you deploy

You need:

- A GitHub account and a private GitHub repository containing this project.
- A Render account connected to that repository.
- A Neon account and a PostgreSQL project.
- Optional: Razorpay Test Mode credentials. Do not use Live Mode for the first
  deployment.

The project directory in this workspace is not currently a Git repository.
Create a private repository and connect it before using Render's Git-based
deploys.

### Keep credentials out of Git

The root `.gitignore` excludes `.env` files and allows only the safe
`.env.example` template to be tracked. Keep real local credentials in the
ignored root `.env`; do not copy them into the deployment document, frontend
environment, or source code.

From PowerShell, in the project directory:

```powershell
git init -b main
git check-ignore -v .env
git status --short --ignored
```

Confirm that `.env` is ignored before staging anything. Then create the
private GitHub repository and follow GitHub's instructions to add the remote.
Stage and inspect the source before committing:

```powershell
git add -A
git status --short
git diff --cached --name-only
```

Confirm the staged list does not contain `.env`, `backend/target`, or
`frontend/node_modules`.

If `.env` or any credential was ever committed, adding it to `.gitignore` is
not enough: remove it from Git history and rotate the affected credentials.
Do not delete the local `.env` as part of this deployment.

### What should and should not be cleaned up

- Keep `backend/Dockerfile`, `frontend/Dockerfile`, `frontend/nginx.conf`, and
  `docker-compose.yml`. Docker Compose remains useful for local development;
  it is not the Render deployment definition.
- Keep all Java, React, SQL migration, and existing `docs/` files. There is no
  reliable evidence that these source files are unused, and removing them
  could break application features.
- `backend/target`, `frontend/node_modules`, and `frontend/dist` are generated
  or dependency directories, not source. They are ignored by Git and should
  not be committed or manually uploaded. Render rebuilds them from the Maven
  project and `package-lock.json`.
- The unused `shopsphere_uploads` Compose volume declaration has been removed.
  The application does not currently write product uploads to a server disk:
  product images are either app-relative paths or data URLs stored in the
  database. Avoid storing new user uploads on Render's local filesystem.

## 2. Create and configure the Neon database

1. In the Neon Console, create a PostgreSQL project. Pick a region reasonably
   close to the Render API region you plan to use.
2. Use the project's primary branch for this first deployment. Do not point a
   public deployment at a temporary development branch.
3. Open **Connect** and select the database and role for ShopSphere. Record the
   connection details privately.
4. This application currently runs Flyway migrations through its normal JDBC
   datasource when Spring Boot starts. Use the **direct** Neon endpoint for
   this deployment; its hostname does **not** contain `-pooler`. The Neon
   pooler uses transaction mode and has session-feature limitations. If you
   later split migrations from runtime traffic, test that design and consider
   a pooled runtime connection separately.
5. The backend expects separate values, not a single `DATABASE_URL`:

   | ShopSphere variable | Value from Neon |
   | --- | --- |
   | `DB_HOST` | Host only, e.g. `ep-example.region.aws.neon.tech`; no scheme, port, path, or query string |
   | `DB_PORT` | `5432` |
   | `DB_NAME` | The database name selected in the Neon connection dialog |
   | `DB_USERNAME` | The Neon role/user |
   | `DB_PASSWORD` | That role's password |
   | `DB_SSL_MODE` | `require` |

   Keep the password in Render's backend environment settings only. Do not
   put it in `VITE_*` variables, a committed file, or a screenshot.

Flyway is enabled in the application. On first backend startup it creates and
updates the schema using the checked-in migrations. Do not manually create
tables first, edit migrations that have already run, or run the migrations
against a different Neon branch by mistake. If Flyway reports a checksum or
validation error, investigate the existing branch and migration history
instead of deleting its data.

## 3. Deploy the Spring Boot API to Render

1. In Render, choose **New → Web Service** and connect the private GitHub
   repository and deployment branch (usually `main`).
2. Configure the service:

   | Setting | Value |
   | --- | --- |
   | Name | For example, `shopsphere-api` |
   | Runtime / Language | **Docker** |
   | Root Directory | `backend` |
   | Dockerfile Path | `Dockerfile` (relative to the root directory) |
   | Docker Build Context | `.` (relative to the root directory) |
   | Region | A Render region reasonably close to Neon |
   | Instance type | **Free** for a test deployment only |

   The existing backend Dockerfile builds with Maven and Java 21. Do not enter
   a separate Maven build command or start command; Render uses that Dockerfile.
3. Add the environment variables below under the API service's **Environment**
   page. Do not set `PORT` yourself: Render supplies it. The backend now listens
   on Render's `PORT` and falls back to `SERVER_PORT`/8088 for local use.
4. Add a health-check path of `/api/products`. It is a public, read-only
   catalog endpoint and checks that the API can reach its database.
5. If you have not created the static site yet, temporarily set `FRONTEND_URL`
   and `CORS_ALLOWED_ORIGINS` to `https://placeholder.invalid`. The API can
   start with this unused origin, but do not use the site for sign-in until
   you replace it with the real frontend URL in step 6 below. You can also
   create the static site first if you already know the API URL.

### Backend environment variables

Set these on the **backend web service**, never on the static frontend:

| Variable | Required value / guidance |
| --- | --- |
| `DB_HOST` | Direct Neon host only; see the Neon table above |
| `DB_PORT` | `5432` |
| `DB_NAME` | Neon database name |
| `DB_USERNAME` | Neon database role |
| `DB_PASSWORD` | Neon role password; mark/store as a secret |
| `DB_SSL_MODE` | `require` |
| `JWT_SECRET` | A new, random secret of at least 32 characters. Generate it securely (for example, `openssl rand -base64 48`) and paste it only into Render. Never reuse a demo or local value. |
| `FRONTEND_URL` | Exact public frontend origin, such as `https://shopsphere-web.onrender.com`; no trailing slash |
| `CORS_ALLOWED_ORIGINS` | The same exact frontend origin. Additional origins may be comma-separated; do not use `*`. |
| `COOKIE_SECURE` | `true` |
| `COOKIE_SAME_SITE` | `Strict` when using the two Render `onrender.com` subdomains |
| `SEED_DATA_ENABLED` | `false` for a real deployment; see the safe first-admin/bootstrap notes below |
| `SEED_DEMO_USERS` | `false` for a real deployment; do not create seeded demo accounts on a public service |
| `OPENAPI_ENABLED` | `false` |
| `MAIL_ENABLED` | `false` until a working mail provider is configured |
| `RAZORPAY_KEY_ID` | Omit/leave blank for COD-only testing, or enter a **Test Mode** key ID |
| `RAZORPAY_KEY_SECRET` | Optional; Test Mode secret only. Store as a secret |
| `RAZORPAY_WEBHOOK_SECRET` | Optional until a webhook is configured; then use the separate webhook secret |

The following variables have safe application defaults and can be omitted
unless you need to change them:

| Variable | Default / when to set |
| --- | --- |
| `JWT_ACCESS_EXPIRATION_MS` | `900000` (15 minutes) |
| `JWT_REFRESH_EXPIRATION_MS` | `604800000` (7 days) |
| `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM` | Mail is disabled by default. Configure these only for a provider and port that work from your Render plan. Never assume Gmail/standard SMTP works on Free. |
| `MAIL_FROM_NAME` | `ShopSphere` |
| `MAIL_NOTIFICATION_POLL_MS` | `10000` |
| `RAZORPAY_BASE_URL` | `https://api.razorpay.com/v1` |
| `PAYMENT_RECONCILE_SCAN_MS`, `PAYMENT_MONITOR_SCAN_MS` | `60000` |
| `SHOP_SELLER_LEGAL_NAME`, `SHOP_GSTIN`, `SHOP_SELLER_STATE_CODE`, `SHOP_SELLER_REGISTERED_ADDRESS`, `SHOP_SUPPORT_EMAIL`, `SHOP_SUPPORT_PHONE` | Optional seller profile data. Enter only verified legal details. |

`SERVER_PORT` is only for local development. Do not set it to `8088` on Render
to override Render's injected `PORT`.

### First admin account and sample catalog

ShopSphere's sample-catalog and demo-user seeds are opt-in. The seed code also
marks demo accounts as email-verified, so creating seeded demo accounts on a
public service is unsafe unless you control the accounts and passwords.

For a disposable demonstration only, you can seed a first admin and sample
catalog on a fresh Neon branch:

1. Before the first backend start, temporarily set
   `SEED_DATA_ENABLED=true` and `SEED_DEMO_USERS=true`.
2. Set `SEED_ADMIN_EMAIL`, `SEED_ADMIN_PASSWORD`, `SEED_CUSTOMER_EMAIL`, and
   `SEED_CUSTOMER_PASSWORD` to accounts/passwords you created solely for this
deployment. Use unique, strong passwords; never reuse local or previously
published demo credentials.
3. Wait for the backend logs to show that migration and startup completed.
4. Immediately set both seed flags back to `false` and remove the two password
   variables from Render, then redeploy. The flags must remain off on later
   deploys because the seed runner can update the seeded accounts.
5. Sign in as the admin and change its password. Do not keep a shared demo
   customer account for real customer use.

For a real store, do not seed demo accounts. Register and verify an owner
account using working email delivery, then inspect that account in Neon SQL
Editor:

```sql
SELECT id, email, role, email_verified, active
FROM users
WHERE lower(email) = lower('owner@example.com');
```

Only after confirming that the query returns exactly one intended, verified,
active account, run this role change:

```sql
UPDATE users
SET role = 'ADMIN'
WHERE lower(email) = lower('owner@example.com')
  AND email_verified = true
  AND active = true;
```

This role update is intentionally manual; the public registration endpoint
does not grant admin access. Keep the SQL Editor session restricted to trusted
operators.

## 4. Deploy the React frontend as a Render Static Site

1. In Render, choose **New → Static Site** and select the same repository and
   branch as the API.
2. Configure:

   | Setting | Value |
   | --- | --- |
   | Name | For example, `shopsphere-web` |
   | Root Directory | `frontend` |
   | Build Command | `npm ci && npm run build` |
   | Publish Directory | `dist` |

3. Add the frontend build-time environment variable:

   | Variable | Value |
   | --- | --- |
   | `VITE_API_URL` | The API's public URL followed by `/api`, e.g. `https://shopsphere-api.onrender.com/api` |

   `VITE_API_URL` is public browser configuration, not a secret. Do not put
   passwords, JWT secrets, database URLs, or Razorpay secrets in any `VITE_*`
   variable. `VITE_BACKEND_URL` is only used by the local Vite development
   proxy and is not required on Render.
4. In the Static Site's **Redirects/Rewrites** settings, add a **Rewrite**:

   | Source | Destination |
   | --- | --- |
   | `/*` | `/index.html` |

   This is required for React Router pages to load when refreshed or opened
   directly. Render serves existing static files before applying this fallback.
5. Wait for the first successful static-site deployment and copy its exact
   HTTPS origin (no trailing slash).
6. Return to the backend's environment settings and set both `FRONTEND_URL`
   and `CORS_ALLOWED_ORIGINS` to that exact origin. Save and redeploy the
   backend.

The frontend uses `withCredentials` for the HTTP-only refresh cookie. Keep
`COOKIE_SECURE=true`; do not put the refresh token in browser storage. The
default `SameSite=Strict` works with the two HTTPS `*.onrender.com` service
subdomains because they share the same site. If you later use custom domains,
use a frontend and API under the same registrable domain and re-test cookie
behavior. Cross-site domains can be blocked by browser third-party-cookie
policies even if CORS is configured.

## 5. Optional: enable Razorpay Test Mode

1. Create/use Razorpay **Test Mode** API credentials.
2. Add `RAZORPAY_KEY_ID` and `RAZORPAY_KEY_SECRET` to the backend service
   environment only.
3. In Razorpay, create a webhook pointing to:

   ```text
   https://YOUR-API.onrender.com/api/payments/razorpay/webhook
   ```

4. Subscribe to the events listed in
   [`payment-operations.md`](./payment-operations.md), and copy the webhook's
   separate signing secret into `RAZORPAY_WEBHOOK_SECRET`.
5. Test successful and failed card attempts, browser dismissal, webhook
   retries, duplicate webhook delivery, and order/payment status in the
   application. Free-service sleeping can delay webhook processing.

Keep the gateway in Test Mode until all these checks pass. Never put the key
secret or webhook secret in the frontend or Git.

## 6. First-deploy verification

1. In the backend Render dashboard, open **Logs**. Confirm that:
   - the service starts on Render's assigned port;
   - Neon TLS/database connection succeeds;
   - Flyway migrations complete without checksum or schema errors; and
   - the application finishes startup.
2. Open `https://YOUR-API.onrender.com/api/products`. It should return a JSON
   product page (an empty page is valid if no products were seeded).
3. Open the Render Static Site URL, navigate to the catalog, and refresh a
   nested route such as a product page. It should still render the SPA.
4. Verify that API requests use the production API URL, not `localhost`.
5. Test registration/email verification only after configuring a working mail
   provider; test login, logout, refresh, and account ownership.
6. Place only a test COD order first. If Razorpay Test Mode is configured,
   verify card checkout and webhook-driven recovery before testing refunds.
7. Check Neon tables and `flyway_schema_history` in the Neon Console. Do not
   store real customer data until backups and recovery have been tested.

## 7. Free-plan limits that affect ShopSphere

These are platform limits, not application bugs. Check the linked plan pages
before deployment because limits can change.

### Render Free

- A Free web service sleeps after 15 minutes without inbound traffic and can
  take about a minute to wake. The first customer request after sleep may time
  out or appear stalled.
- The current Free web-service plan has 0.1 CPU and 512 MB RAM. Render also
  documents 750 Free instance hours per workspace/month; sleeping services do
  not consume instance hours. Bandwidth and build limits are shared at the
  workspace level.
- Free web services have an ephemeral filesystem. Files written there are
  lost on restart, redeploy, or sleep. This application stores product-image
  data in the database or uses app-relative paths; do not add local-disk
  uploads without durable object storage.
- Free web services cannot use persistent disks and may be restarted or
  suspended. Shared bandwidth and build limits also apply.
- Render Free blocks outbound SMTP on ports 25, 465, and 587. With
  `MAIL_ENABLED=false`, the app cannot deliver verification, password-reset,
  order, delivery, or refund emails. This also prevents normal customer
  registration/verification flows from being complete. A mail provider with a
  supported alternative transport/port or a paid service is needed; confirm
  provider and Render compatibility before relying on it.
- Render describes Free instances as unsuitable for production applications.

### Neon Free

- As checked on 2026-12-23, Neon documents 100 CU-hours and 1 GB of storage
  per Free project, 5 GB of public network transfer per project, and scale to
  zero after five minutes of inactivity. These limits can change; monitor the
  Neon dashboard and plan page.
- The first query after Neon scales to zero can be slower. Combined with
  Render's cold start, this makes the first request after inactivity
  noticeably slower.
- Base64 image data is stored in PostgreSQL by this application. Large
  product images consume database storage and egress; keep demonstration
  images small and plan external object storage/CDN for a real catalog.
- Free plans do not provide the production-level support/SLA expectations
  needed for order processing. Configure backups and regularly test a restore
  before storing valuable customer or order data.

## 8. Troubleshooting

| Symptom | Check |
| --- | --- |
| Docker build cannot find `pom.xml` | Set backend Root Directory to `backend`; Dockerfile and build context should be relative to that directory. |
| App exits with “Could not resolve placeholder” | Add the required backend variables, especially Neon `DB_*`, `JWT_SECRET`, and `FRONTEND_URL`. Optional seed/mail/payment properties have safe defaults in this version. |
| JDBC connection or SSL failure | `DB_HOST` must be a hostname only; use the direct Neon host and set `DB_SSL_MODE=require`. Check Neon database/role/password and the selected project/branch. |
| Flyway migration fails | Read the first migration error in Render logs. Check `flyway_schema_history`; do not delete the schema or edit a migration that has already run. |
| Frontend shows network/CORS errors | `VITE_API_URL` must be the full API origin ending in `/api`. Set `FRONTEND_URL` and `CORS_ALLOWED_ORIGINS` to the exact frontend origin, including `https://` and excluding a trailing slash. Rebuild the static site after changing `VITE_API_URL`. |
| Login repeatedly returns to sign-in | Confirm HTTPS, `COOKIE_SECURE=true`, `COOKIE_SAME_SITE=Strict`, exact CORS origin, and the browser's cookie settings. Keep frontend/API on same-site domains. |
| Refreshing a nested frontend page gives 404 | Add the static-site Rewrite `/*` → `/index.html`. |
| Verification or order email never arrives | Check `MAIL_ENABLED`, provider settings, and Render's outbound SMTP restrictions. Standard SMTP ports are blocked on Render Free. |
| Card payment reports not configured | Set valid Razorpay Test Mode keys on the backend, not the frontend. Check backend logs and the webhook signing secret. |
| First request is very slow | Render Free and Neon Free can both sleep. This is expected on idle free resources; it is not suitable for a low-latency production storefront. |
| Service restarts or runs out of memory | Review Render logs and resource metrics. The Free web service has limited memory/CPU; reduce workload or move to a paid instance before real traffic. |

## 9. Production-readiness checklist

Before serving real customers:

- Move the API to an always-on paid Render instance or another production
  platform, and choose a Neon plan/region with suitable capacity and support.
- Configure reliable email delivery and verify all email links use the real
  HTTPS frontend domain.
- Use a custom domain and test the refresh cookie/CORS configuration in
  production browsers.
- Keep seed flags off; provision admin access through a controlled process.
- Use Razorpay Live credentials only after provider onboarding, webhook
  verification, end-to-end testing, refund reconciliation, and alerting.
- Add durable object storage/CDN for product images instead of growing the
  database with large base64 image data.
- Set up database backups, restore drills, monitoring, log retention, and
  alerts for payment, email-outbox, and delivery failures.
- Review tax/invoice requirements with a qualified advisor. The current PDF
  receipt is not a GST-compliant tax invoice.
- Load-test the complete API and browser flows, then complete a security
  review before launch.

## Official platform references

- [Render free services and limitations](https://render.com/docs/free)
- [Render Docker deploys](https://render.com/docs/docker)
- [Render static sites](https://render.com/docs/static-sites)
- [Render monorepo/root-directory settings](https://render.com/docs/monorepo-support)
- [Render environment variables and secrets](https://render.com/docs/configure-environment-variables)
- [Render static-site rewrites](https://render.com/docs/redirects-rewrites)
- [Render health checks](https://render.com/docs/health-checks)
- [Neon connection methods](https://neon.com/docs/connect/choose-connection)
- [Neon connection pooling and direct connections](https://neon.com/docs/connect/connection-pooling)
- [Neon plans and limits](https://neon.com/docs/introduction/plans)
