# Fresh.in Standalone Backend (`fresh-backend`)

Standalone Java 21 / Spring Boot `4.0.10` REST API supporting both the **Fresh.in Customer Portal** and **Fresh.in Admin Portal** over a shared MySQL 8 database.

This delivery package contains only the standalone backend, database migrations (`V1`–`V10`), configuration templates, Postman collection/environment, API documentation, and verification report. Frontend portals and FE–BE integration are maintained separately.

---

## Quick Links

- **REST API Reference:** [API_DOCUMENTATION.md](./API_DOCUMENTATION.md)
- **Payment Gateway Guide (Cashfree Sandbox + COD):** [docs/PAYMENT_GATEWAY_INTEGRATION.md](./docs/PAYMENT_GATEWAY_INTEGRATION.md)
- **Three-Channel Notification Guide (In-App, SMS, WhatsApp):** [docs/NOTIFICATION_API_INTEGRATION.md](./docs/NOTIFICATION_API_INTEGRATION.md)
- **Test & Verification Report:** [TEST_AND_VERIFICATION_REPORT.md](./TEST_AND_VERIFICATION_REPORT.md)
- **Environment Template:** [.env.example](./.env.example)
- **Postman Collection:** [postman/Fresh.in-Payment-Gateway-Sandbox.postman_collection.json](./postman/Fresh.in-Payment-Gateway-Sandbox.postman_collection.json)
- **Postman Environment:** [postman/Fresh.in-Payment-Sandbox.postman_environment.json](./postman/Fresh.in-Payment-Sandbox.postman_environment.json)

---

## 1. Technology Stack & Architecture

- **Runtime:** Java 21, Spring Boot `4.0.10` (Maven Wrapper included: `mvnw.cmd` / `mvnw`)
- **Security:** Stateless Spring Security, BCrypt passwords, HMAC-SHA256 JWT (`jjwt 0.12.6`), single-token revocation on logout (`revoked_tokens`), token-version invalidation on password reset (`users.token_version`), role-based access (`CUSTOMER`, `ADMIN`), strict owner isolation
- **Persistence & Concurrency:** Spring Data JPA / Hibernate (`ddl-auto=validate`), MySQL 8 (`mysql-connector-j`), Flyway (`V1`–`V10`), pessimistic locking (`PESSIMISTIC_WRITE`) for checkout, inventory adjustments, subcategory reassignment, payment initiation reservations, and webhook claiming, plus explicit UTC timestamp JDBC mapping (`UtcTimestampJdbcType`) for `DATETIME(6)` payment records
- **Payments:** Cashfree Sandbox (`api-version: 2025-01-01`) via provider-neutral `PaymentGatewayClient` + offline **Cash on Delivery (`COD`)**
- **Notifications:** Event-driven post-commit notifications across **In-App**, **SMS** (`mock`/`http`), and **WhatsApp** (`mock`/`meta`) with durable `notification_deliveries` tracking and bounded retry scheduler
- **OpenAPI / Swagger:** `springdoc-openapi-starter-webmvc-ui` (`3.0.2`)

---

## 2. Environment Variables & Templates

All secrets, credentials, and environment-specific settings are externalized. Copy `.env.example` to `.env` (or export variables directly in your shell) before starting against MySQL. **Never commit `.env` or real credentials.**

| Variable | Required | Default | Description |
| --- | --- | --- | --- |
| `SERVER_PORT` | No | `8080` | HTTP server port |
| `DB_URL` | Yes (MySQL) | `jdbc:mysql://localhost:3306/freshin_backend?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC` | MySQL 8 JDBC URL |
| `DB_USERNAME` | Yes (MySQL) | `root` | MySQL username |
| `DB_PASSWORD` | Yes (MySQL) | _(empty)_ | MySQL password |
| `JPA_DDL_AUTO` | No | `validate` | Hibernate schema validation mode (keep `validate` with Flyway) |
| `JPA_SHOW_SQL` | No | `false` | Log SQL statements |
| `FLYWAY_ENABLED` | No | `true` | Run Flyway `V1`–`V10` migrations on startup |
| `FLYWAY_BASELINE_ON_MIGRATE` | No | `true` | Baseline non-empty schema automatically if needed |
| `JWT_SECRET` | **Yes** | _(empty)_ | HMAC signing key (**minimum 32 characters**) |
| `JWT_EXPIRATION_MS` | No | `86400000` | JWT validity (24 hours) |
| `CORS_ALLOWED_ORIGINS` | No | `http://localhost:5173,http://localhost:5175,http://localhost:8081,http://localhost:19006,https://fresh-in-customer.vercel.app` | Comma-separated frontend origins (`*` rejected) |
| `MAIL_ENABLED` | No | `false` | Enable SMTP email dispatch (`true`/`false`) |
| `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM`, `MAIL_SMTP_AUTH`, `MAIL_SMTP_STARTTLS` | If `MAIL_ENABLED=true` | `587`, `no-reply@fresh.in` | SMTP settings for password reset emails |
| `APP_CUSTOMER_RESET_PASSWORD_URL`, `APP_ADMIN_RESET_PASSWORD_URL` | No | `http://localhost:8081/reset-password`, `http://localhost:5175/reset-password` | Frontend password reset URLs (`?token=...`) |
| `PASSWORD_RESET_EXPIRY_MINUTES`, `PASSWORD_RESET_COOLDOWN_SECONDS` | No | `15`, `60` | Token TTL and resend cooldown |
| `UPLOAD_DIR` | No | `uploads` | Uploaded product images served at `/uploads/**` |
| `SEED_ADMIN_EMAIL`, `SEED_ADMIN_PASSWORD`, `SEED_ADMIN_NAME` | Optional | _(empty)_ | Bootstraps one initial `ADMIN` user on startup if password >= 8 chars |
| `PAYMENT_GATEWAY_PROVIDER` | Optional | _(empty)_ | Set `CASHFREE` to enable Cashfree Sandbox; leave blank to run `COD`-only |
| `PAYMENT_GATEWAY_ENVIRONMENT` | No | `SANDBOX` | Enforced `SANDBOX`-only in this build |
| `PAYMENT_GATEWAY_KEY_ID`, `PAYMENT_GATEWAY_KEY_SECRET`, `PAYMENT_GATEWAY_WEBHOOK_SECRET` | If `CASHFREE` enabled | _(empty)_ | Sandbox Client ID, Secret Key, and optional Webhook Secret |
| `CASHFREE_BASE_URL`, `CASHFREE_API_VERSION` | No | `https://sandbox.cashfree.com/pg`, `2025-01-01` | Cashfree Sandbox endpoint and API version |
| `CASHFREE_CONNECT_TIMEOUT_MS`, `CASHFREE_READ_TIMEOUT_MS`, `CASHFREE_SESSION_EXPIRY_MINUTES` | No | `5000`, `10000`, `30` | HTTP timeouts and order expiry duration |
| `CASHFREE_DEFAULT_RETURN_URL`, `CASHFREE_DEFAULT_NOTIFY_URL` | Optional | _(empty)_ | Server-configured checkout return URL and webhook notify URL |
| `CASHFREE_WEBHOOK_TOLERANCE_SECONDS`, `CASHFREE_WEBHOOK_STALE_SECONDS` | No | `0`, `120` | Webhook timestamp tolerance (`0` allows delayed retries with HMAC verification) and stale `PROCESSING` lease recovery |
| `NOTIFICATION_*` | No | In-App `true`, SMS/WhatsApp `false` (`mock`) | Notification retry, scheduler, and optional HTTP/Meta provider config (see [docs/NOTIFICATION_API_INTEGRATION.md](./docs/NOTIFICATION_API_INTEGRATION.md)) |

---

## 3. MySQL 8 & Flyway Database Setup (`V1`–`V10`)

1. Ensure **Java 21** and **MySQL 8.x** (InnoDB) are installed and running.
2. Create an empty MySQL schema matching `DB_URL`:
   ```sql
   CREATE DATABASE freshin_backend CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
   ```
3. Keep `FLYWAY_ENABLED=true` and `JPA_DDL_AUTO=validate`. On first startup, Flyway executes migrations `V1` through `V10` in strict order:
   - `V1__init_schema.sql`: Core 23 relational tables (`roles`, `markets`, `users`, `user_roles`, `categories`, `subcategories`, `products`, `suppliers`, `vendor_listings`, `inventory_movements`, `carts`, `cart_items`, `wishlists`, `addresses`, `coupons`, `orders`, `order_items`, `order_status_history`, `payments`, `delivery_partners`, `order_deliveries`, `coupon_usages`, `store_settings`).
   - `V2__seed_core_data.sql`: Idempotent reference rows (`CUSTOMER` & `ADMIN` roles, 5 hub markets `HYD`/`BLR`/`MUM`/`DEL`/`CHN`, default `store_settings`, base categories & subcategories). No fake customer accounts, sample orders, or hardcoded user passwords are created.
   - `V3__create_revoked_tokens.sql`: SHA-256 JWT logout revocation store (`revoked_tokens`).
   - `V4__add_password_reset_and_token_version.sql`: `users.token_version` + `password_reset_tokens`.
   - `V5__extend_payments_for_gateway_sessions.sql`: Cashfree session, reconciliation, and reservation/lease columns on `payments`.
   - `V6__create_payment_attempts.sql`: Per-attempt gateway audit history (`payment_attempts`).
   - `V7__create_payment_webhook_events.sql`: Webhook deduplication & stale-claim recovery table (`payment_webhook_events`).
   - `V8__add_order_idempotency_key.sql`: Checkout `Idempotency-Key` and `request_hash` uniqueness on `orders`.
   - `V9__create_notifications_and_delivery_tracking.sql`: `notifications`, `customer_notification_preferences`, and `notification_deliveries`.
   - `V10__set_sms_default_false_in_notification_preferences.sql`: Explicit opt-in default (`sms_enabled = FALSE`).

---

## 4. Running the Backend

From inside `fresh-backend-standalone-delivery/`:

### Option A — Run Without Cashfree Credentials (COD-Ready Default)

You can start and demonstrate the entire backend without Cashfree Sandbox credentials:
- `PAYMENT_GATEWAY_PROVIDER` stays empty/unset.
- Customer registration/login, catalog, cart, coupons, checkout, orders, COD payments, admin portal CRUD/inventory/delivery/settings, and in-app notifications all operate normally.
- **COD Flow Without Cashfree:**
  1. Place an order via `POST /api/orders` with `"paymentMethod": "COD"` (`order.paymentStatus = COD_PENDING`).
  2. Optionally call `POST /api/payments/initiate` with `"paymentMethod": "COD"` -> creates/reuses offline payment (`status = COD_PENDING`, `gatewayName = OFFLINE_COD`).
  3. Admin transitions the order (or delivery) to `DELIVERED` -> backend automatically settles the payment to `PAID`.
- Calling `POST /api/payments/initiate` or `POST /api/payments/verify` with `UPI`/`CARD` while gateway env vars are unset cleanly fails closed with `503 Service Unavailable`.

**Windows PowerShell:**
```powershell
$env:DB_URL="jdbc:mysql://localhost:3306/freshin_backend?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"
$env:DB_USERNAME="root"
$env:DB_PASSWORD="your-mysql-password"
$env:JWT_SECRET="replace-with-a-strong-random-jwt-secret-at-least-32-chars"
$env:SEED_ADMIN_EMAIL="admin@fresh.in"
$env:SEED_ADMIN_PASSWORD="StrongAdminPassword12"

.\mvnw.cmd spring-boot:run
```

**macOS / Linux Bash:**
```bash
export DB_URL="jdbc:mysql://localhost:3306/freshin_backend?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"
export DB_USERNAME="root"
export DB_PASSWORD="your-mysql-password"
export JWT_SECRET="replace-with-a-strong-random-jwt-secret-at-least-32-chars"
export SEED_ADMIN_EMAIL="admin@fresh.in"
export SEED_ADMIN_PASSWORD="StrongAdminPassword12"

./mvnw spring-boot:run
```

### Option B — Configure Cashfree Sandbox Later

Once company Cashfree Sandbox credentials are available, supply them via environment variables (keep `PAYMENT_GATEWAY_ENVIRONMENT=SANDBOX`):
```powershell
$env:PAYMENT_GATEWAY_PROVIDER="CASHFREE"
$env:PAYMENT_GATEWAY_ENVIRONMENT="SANDBOX"
$env:PAYMENT_GATEWAY_KEY_ID="<cashfree-sandbox-client-id>"
$env:PAYMENT_GATEWAY_KEY_SECRET="<cashfree-sandbox-client-secret>"
$env:PAYMENT_GATEWAY_WEBHOOK_SECRET="<optional-webhook-secret-or-same-client-secret>"
$env:CASHFREE_DEFAULT_RETURN_URL="http://localhost:8081/payment-status"
```
Never set production/live credentials or change `CASHFREE_BASE_URL` to a live endpoint in this sandbox-only build.

### Packaging & Standalone JAR

```powershell
.\mvnw.cmd clean package -DskipTests
java -jar target\fresh-backend-0.0.1-SNAPSHOT.jar
```

---

## 5. Running the Automated Test Suite

The automated suite runs against isolated in-memory H2 in MySQL compatibility mode (`application-test.properties` / `application-flyway-test.properties`) and requires **no MySQL server, SMTP server, or Cashfree account**:

```powershell
.\mvnw.cmd test
```

See [TEST_AND_VERIFICATION_REPORT.md](./TEST_AND_VERIFICATION_REPORT.md) for the full H2 and MySQL 8.0.46 verification summary.

---

## 6. Postman Collection & Swagger UI

### Postman Import & Quick Verification
1. Open Postman -> **Import**.
2. Import both files from `postman/`:
   - `postman/Fresh.in-Payment-Gateway-Sandbox.postman_collection.json` (6 folders, 24 requests, v2.1.0)
   - `postman/Fresh.in-Payment-Sandbox.postman_environment.json` (13 environment variables)
3. Select the **`Fresh.in Payment Sandbox (Standalone Backend)`** environment in Postman.
4. Ensure `base_url` matches your running backend (default `http://localhost:8080`).
5. Update `webhook_secret` in Postman only when running simulated webhook HMAC requests against a local backend started with that matching `PAYMENT_GATEWAY_WEBHOOK_SECRET` / `PAYMENT_GATEWAY_KEY_SECRET`.
6. Execute sequentially across folders `0`–`5` (note inside Folder `4`, `4.1 UPI`, `4.2 CARD`, and `4.3 COD` are mutually exclusive payment methods on separate orders).

### Swagger UI / OpenAPI
When running locally on port `8080`:
- **Swagger UI:** `http://localhost:8080/swagger-ui/index.html`
- **All API Docs:** `http://localhost:8080/v3/api-docs`
- **Customer & Public APIs:** `http://localhost:8080/v3/api-docs/customer-and-public`
- **Admin Portal APIs:** `http://localhost:8080/v3/api-docs/admin-portal`

---

## 7. Known Limitations & Pending External Dependencies

1. **Live Cashfree Sandbox Verification Pending:** Live calls against `https://sandbox.cashfree.com/pg` (real `payment_session_id` generation, Hosted Checkout completion, and Cashfree-signed callbacks) require company Cashfree Sandbox merchant keys. All HTTP, HMAC, recovery, fencing, and webhook contracts have been verified locally using stubs/mocks and MySQL 8.0.46 concurrency tests.
2. **Frontend Integration Owned Separately:** Cashfree JS/RN Hosted Checkout SDK rendering, portal UI wiring, and SMS/WhatsApp opt-in UI belong to the frontend owner (Mahesh).
3. **Production Gateway & Live Messaging Dependencies Pending:** Enabling live Cashfree production payments, live Indian transactional SMS (`NOTIFICATION_SMS_PROVIDER=http`, DLT Entity/Template approvals), or live Meta WhatsApp Cloud API (`NOTIFICATION_WHATSAPP_PROVIDER=meta`, WABA + approved templates) requires company accounts and regulatory/template approvals. External sends stop at `ACCEPTED` because provider delivery-receipt webhooks are not yet implemented.
4. **Simultaneous Empty-DB Cold-Start Admin Seed Caveat:** `DataInitializer` bootstraps `SEED_ADMIN_EMAIL` at startup; if two instances start simultaneously against a completely empty `users` table before any admin exists, one instance could hit a unique email conflict cleanly without corrupting data, whereas starting one instance first (or running with an already-seeded `ADMIN` user) is idempotent.
