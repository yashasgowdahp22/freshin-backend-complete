# Fresh.in Customer Notification API & Three-Channel Integration Guide

This document defines the exact REST contracts, authentication rules, environment configuration, delivery tracking behaviour, and frontend integration boundaries for the Fresh.in Customer Notification System (**In-App**, **SMS**, and **WhatsApp**).

> **Base URL (Local Default):** `http://localhost:8080`
> **OpenAPI Group:** `customer-and-public` (`/v3/api-docs/customer-and-public`)

---

## 1. Authentication & Required Headers

All `/api/notifications/**` endpoints require an authenticated **Customer** JWT (`ROLE_CUSTOMER`).

| Header | Required | Value |
|---|---|---|
| `Authorization` | Yes | `Bearer <customer_jwt_token>` |
| `Accept` | Recommended | `application/json` |
| `Content-Type` | Required for `PUT` / `PATCH` JSON bodies | `application/json` |

### Security Behaviour
- **Missing or invalid/revoked JWT:** Returns `401 Unauthorized`.
- **Admin JWT calling customer notification endpoints:** Returns `403 Forbidden` (`@PreAuthorize("hasRole('CUSTOMER')")`).
- **Customer isolation:** Notifications and preferences are always scoped by the authenticated user ID from the JWT. Accessing or updating another customer's notification ID returns `404 Not Found` (preventing ID enumeration).

---

## 2. In-App Notification Endpoints (For Bell & Dropdown Panel)

These endpoints power the existing Customer Portal `Header` unread dot (`unreadCount`), `NotificationPanel` list (`id`, `title`, `message`, plus `type`, `orderId`, `read`, `createdAt`), and read-state synchronization.

### 2.1 Retrieve Customer Notifications (Paginated)
- **Method & URL:** `GET /api/notifications`
- **Full Example URL:** `http://localhost:8080/api/notifications?unreadOnly=false&page=0&size=20`
- **Query Parameters:**
  - `unreadOnly` (`boolean`, optional, default `false`): When `true`, returns only unread notifications.
  - `page` (`integer`, optional, default `0`, min `0`): Zero-based page index.
  - `size` (`integer`, optional, default `20`, min `1`, max `100`): Page size.
- **Ordering:** Newest first (`createdAt DESC, id DESC`).
- **Success Response (`200 OK`):**
```json
{
  "content": [
    {
      "id": 42,
      "orderId": 108,
      "orderNumber": "ORD-20261211-108",
      "type": "ORDER_DISPATCHED",
      "title": "Order Out for Delivery",
      "message": "Your order ORD-20261211-108 has been dispatched and is out for delivery.",
      "read": false,
      "readAt": null,
      "createdAt": "2026-12-11T14:25:10.123456"
    }
  ],
  "page": 0,
  "size": 20,
  "totalElements": 1,
  "totalPages": 1,
  "hasMore": false
}
```
- **Pagination Structure (`PagedResponseDTO<NotificationResponseDTO>`):**
  - `content`: array of notification items
  - `page`: current zero-based page number
  - `size`: requested page size
  - `totalElements`: total matching notifications for this customer
  - `totalPages`: total pages available
  - `hasMore`: `true` when additional pages follow (`page + 1 < totalPages`)

### 2.2 Retrieve Unread Notification Count
- **Method & URL:** `GET /api/notifications/unread-count`
- **Full Example URL:** `http://localhost:8080/api/notifications/unread-count`
- **Success Response (`200 OK`):**
```json
{
  "unreadCount": 3
}
```
- **Frontend Usage:** Pass `unreadCount` directly to `Header` (`unreadCount > 0` renders the unread indicator dot).

### 2.3 Mark an Individual Notification as Read
- **Method & URL:** `PATCH /api/notifications/{id}/read`
- **Full Example URL:** `http://localhost:8080/api/notifications/42/read`
- **Request Body:** None
- **Behaviour:** Sets `read = true` and records `readAt` if currently unread. Idempotent if already read (preserves original `readAt`).
- **Success Response (`200 OK`):**
```json
{
  "id": 42,
  "orderId": 108,
  "orderNumber": "ORD-20261211-108",
  "type": "ORDER_DISPATCHED",
  "title": "Order Out for Delivery",
  "message": "Your order ORD-20261211-108 has been dispatched and is out for delivery.",
  "read": true,
  "readAt": "2026-12-11T14:28:05.500120",
  "createdAt": "2026-12-11T14:25:10.123456"
}
```

### 2.4 Mark All Notifications as Read
- **Method & URL:** `PATCH /api/notifications/read-all`
- **Full Example URL:** `http://localhost:8080/api/notifications/read-all`
- **Request Body:** None
- **Success Response (`200 OK`):**
```json
{
  "updatedCount": 3,
  "unreadCount": 0
}
```

---

## 3. Customer Notification Preference Endpoints (In-App, SMS, WhatsApp)

Customer preferences are stored independently from system-level provider settings and mobile numbers. Customers can view or update their own channel preferences through `/api/notifications/preferences`, while customer mobile numbers continue to be managed via `PUT /api/profile` / `PATCH /api/profile`.

### 3.1 Get Current Customer Preferences
- **Method & URL:** `GET /api/notifications/preferences`
- **Full Example URL:** `http://localhost:8080/api/notifications/preferences`
- **Default Behaviour Before First Update:**
  - `inAppEnabled`: `true`
  - `smsEnabled`: `false` (explicit customer opt-in required; having a valid registered mobile number does **not** automatically opt a customer into SMS)
  - `whatsappEnabled`: `false` (explicit customer opt-in required per WhatsApp Business policy)
  - `updatedAt`: `null` before the customer saves a preference update for the first time; populated with an ISO-8601 timestamp after the first `PUT` or `PATCH`.
- **Success Response (`200 OK`, Before First Preference Update):**
```json
{
  "inAppEnabled": true,
  "smsEnabled": false,
  "whatsappEnabled": false,
  "mobileAvailable": true,
  "maskedMobile": "******3210",
  "systemChannels": {
    "inAppEnabled": true,
    "smsEnabled": false,
    "whatsappEnabled": false
  },
  "updatedAt": null
}
```
- **Note on `systemChannels`:** Indicates whether the backend deployment currently has In-App, SMS, and WhatsApp channels enabled globally (never exposes provider URLs, keys, or tokens). If `mobileAvailable` is `false`, the frontend should disable enabling SMS/WhatsApp toggles until the customer saves a valid 10-digit Indian mobile number on `/api/profile`.

### 3.2 Update Current Customer Preferences
- **Method & URL:**
  - `PUT /api/notifications/preferences`
  - `PATCH /api/notifications/preferences`
- **Full Example URL:** `http://localhost:8080/api/notifications/preferences`
- **Request Body JSON Example (Full or Partial):**
```json
{
  "inAppEnabled": true,
  "smsEnabled": true,
  "whatsappEnabled": true
}
```
- **Validation Rules:**
  - At least one of `inAppEnabled`, `smsEnabled`, or `whatsappEnabled` must be non-null (`400 Bad Request` if all omitted / `{}`).
  - Setting `smsEnabled: true` or `whatsappEnabled: true` requires the customer's registered mobile number (`users.mobile`) to be present and valid (`^[6-9]\d{9}$` or valid E.164). Otherwise the backend rejects the update with `400 Bad Request`.
  - Disabling any channel (`false`) is always allowed and operates independently per channel.
- **Success Response (`200 OK`):** Returns the updated `NotificationPreferenceResponseDTO` (same schema as `GET /api/notifications/preferences`, with `updatedAt` populated). Concurrent partial `PATCH` updates for the same customer serialize safely without overwriting sibling flags.

### 3.3 Related Customer Profile Endpoint (Mobile Number Prerequisite)
- `GET /api/profile` / `PUT /api/profile` / `PATCH /api/profile`
  - Customer mobile number validation follows `^$|^[6-9]\d{9}$` (Indian 10-digit mobile number). Updating `mobile` on `/api/profile` immediately updates `mobileAvailable` and `maskedMobile` on `/api/notifications/preferences`.

---

## 4. Standard Error Responses

Errors follow the global `ApiErrorResponse` structure:

### Validation / Missing Mobile Error (`400 Bad Request`)
```json
{
  "timestamp": "2026-12-11T14:32:10.421",
  "status": 400,
  "error": "Bad Request",
  "message": "A valid registered mobile number is required to enable SMS or WhatsApp notifications",
  "path": "/api/notifications/preferences"
}
```

### Parameter Constraint Error (`400 Bad Request`, e.g. `size=500`)
```json
{
  "timestamp": "2026-12-11T14:32:45.100",
  "status": 400,
  "error": "Bad Request",
  "message": "must be less than or equal to 100",
  "path": "/api/notifications",
  "validationErrors": {
    "size": "must be less than or equal to 100"
  }
}
```

### Notification Not Found / Cross-Customer Isolation (`404 Not Found`)
```json
{
  "timestamp": "2026-12-11T14:33:01.050",
  "status": 404,
  "error": "Not Found",
  "message": "Notification not found",
  "path": "/api/notifications/999/read"
}
```

### Unauthenticated (`401 Unauthorized`) & Wrong Role (`403 Forbidden`)
```json
{
  "timestamp": "2026-12-11T14:33:15.200",
  "status": 401,
  "error": "Unauthorized",
  "message": "Authentication is required.",
  "path": "/api/notifications"
}
```

---

## 5. Automatic Backend Event Triggers

Transactional notifications across In-App, SMS, and WhatsApp are **generated automatically by the backend** strictly **after** the underlying business database transaction commits (`@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)`). Failed or rolled-back operations never trigger notifications.

| Notification `type` | Backend Trigger Point | Deduplication `eventKey` | Default WhatsApp Template Name |
|---|---|---|---|
| `ORDER_PLACED` | `POST /api/orders` (new checkout committed; skipped on idempotent replay) | `ORDER_PLACED:order:{orderId}` | `freshin_order_placed` |
| `PAYMENT_SUCCESS` | Online payment confirmed (`POST /api/payments/verify`, Cashfree webhook, `GET /api/payments/{id}/status?sync=true`) | `PAYMENT_SUCCESS:order:{orderId}` | `freshin_payment_confirmed` |
| `PAYMENT_FAILED` | Confirmed gateway `FAILED` payment attempt recorded (does not contain card/UPI/bank details) | `PAYMENT_FAILED:order:{orderId}:ref:{attemptRef}` | `freshin_payment_failed` |
| `ORDER_DISPATCHED` | Admin order status -> `OUT_FOR_DELIVERY` or delivery -> `IN_TRANSIT` | `ORDER_DISPATCHED:order:{orderId}` | `freshin_order_dispatched` |
| `ORDER_DELIVERED` | Admin order status -> `DELIVERED` or delivery -> `DELIVERED` | `ORDER_DELIVERED:order:{orderId}` | `freshin_order_delivered` |
| `ORDER_CANCELLED` | Customer `POST /api/orders/{id}/cancel` or Admin status -> `CANCELLED` | `ORDER_CANCELLED:order:{orderId}` | `freshin_order_cancelled` |

### What the Frontend MUST and MUST NOT Do
- **MUST:**
  - Fetch `GET /api/notifications/unread-count` and `GET /api/notifications` when the customer is authenticated.
  - Refresh notifications after placing an order, completing payment verification, or cancelling an order.
  - Call `PATCH /api/notifications/{id}/read` or `PATCH /api/notifications/read-all` when the user reads items or clears unread count.
  - Use `GET /api/notifications/preferences` and `PUT` / `PATCH /api/notifications/preferences` for SMS and WhatsApp opt-in/opt-out settings UI.
- **MUST NOT:**
  - Never try to trigger arbitrary SMS or WhatsApp messages from the frontend (no send-SMS/send-WhatsApp endpoint is exposed to clients).
  - Never hardcode or store SMS/WhatsApp provider URLs, API keys, or access tokens in frontend code.
  - Never clear `unreadCount` locally without calling the mark-read endpoint.

---

## 6. Delivery Status, Retries & Duplicate Prevention

Each notification event writes a durable audit record per channel in `notification_deliveries` (without logging raw phone numbers or provider secrets):

- **Statuses:**
  - `QUEUED` — prepared after commit and awaiting initial dispatch (also eligible for crash recovery if older than `NOTIFICATION_STALE_QUEUED_SECONDS`)
  - `DISPATCHING` — atomically claimed by a worker with a time-limited lease (`NOTIFICATION_CLAIM_LEASE_SECONDS`) so concurrent workers cannot double-send and crashed leases recover cleanly
  - `DELIVERED` — confirmed persisted/delivered (used exclusively by `IN_APP_DB`)
  - `ACCEPTED` — accepted by external SMS/WhatsApp provider HTTP API. **Note:** Delivery-receipt callbacks/webhooks from SMS or WhatsApp providers are **not implemented** yet, so external sends stop at `ACCEPTED` and never falsely claim handset `DELIVERED`.
  - `FAILED` — temporary provider failure (`429`, `5xx`, network/timeout) eligible for bounded exponential-backoff retry
  - `PERMANENTLY_FAILED` — non-retryable configuration/4xx/template rejection or `maxRetries` exhausted (including expired worker leases at `maxRetries`)
  - `SKIPPED_DISABLED` — skipped because channel is disabled globally or customer has not opted in
  - `SKIPPED_NO_MOBILE` — skipped because customer lacks a valid registered mobile number
- **Automatic Retry Scheduler & Atomic Claiming:** When `NOTIFICATION_RETRY_SCHEDULER_ENABLED=true` (enabled by default in production configuration, disabled in test profiles), `NotificationRetryScheduler` periodically runs `retryDueDeliveries()` every `NOTIFICATION_RETRY_INTERVAL_MS` ms (default `30000`, initial delay `15000`). Each eligible row (`FAILED` with due `nextRetryAt`, stale `QUEUED` older than `NOTIFICATION_STALE_QUEUED_SECONDS`, or expired `DISPATCHING` lease) is atomically claimed in a short DB transaction (`DISPATCHING` + incremented `attemptCount` + lease expiration) before making any external HTTP call.
- **Bounded Retries:** Retries run up to `NOTIFICATION_MAX_RETRIES` (default `3`) with exponential delay `initialDelaySeconds * backoffMultiplier^(attempt - 1)`. Provider failures never roll back completed order, payment, or delivery transactions.
- **Duplicate Prevention:** Enforced both via atomic conditional DB claiming + unique constraints `uk_notification_event_key` (`notifications.event_key`) and `uk_nd_event_channel` (`notification_deliveries(event_key, channel)`).

---

## 7. Production Environment Variables & Provider Setup

Supply all credentials only via `.env` / deployment secrets (never commit live values):

```properties
NOTIFICATION_DEFAULT_COUNTRY_CODE=+91
NOTIFICATION_ASYNC_DISPATCH=true
NOTIFICATION_MAX_RETRIES=3
NOTIFICATION_RETRY_DELAY_SECONDS=30
NOTIFICATION_RETRY_BACKOFF_MULTIPLIER=2
NOTIFICATION_RETRY_SCHEDULER_ENABLED=true
NOTIFICATION_RETRY_INTERVAL_MS=30000
NOTIFICATION_RETRY_INITIAL_DELAY_MS=15000
NOTIFICATION_STALE_QUEUED_SECONDS=120
NOTIFICATION_CLAIM_LEASE_SECONDS=60

# Channel Toggles
NOTIFICATION_IN_APP_ENABLED=true
NOTIFICATION_SMS_ENABLED=false
NOTIFICATION_WHATSAPP_ENABLED=false

# SMS Provider Configuration (mock | http) — use HTTPS URLs in production
NOTIFICATION_SMS_PROVIDER=mock
NOTIFICATION_SMS_API_URL=
NOTIFICATION_SMS_API_KEY=
NOTIFICATION_SMS_AUTH_TOKEN=
NOTIFICATION_SMS_SENDER_ID=
NOTIFICATION_SMS_CONNECT_TIMEOUT_MS=3000
NOTIFICATION_SMS_READ_TIMEOUT_MS=5000

# WhatsApp Cloud API / Template Provider Configuration (mock | meta) — use HTTPS URLs in production
NOTIFICATION_WHATSAPP_PROVIDER=mock
# Option A: Full endpoint URL override; Option B: leave api-url blank and set NOTIFICATION_WHATSAPP_PHONE_NUMBER_ID
NOTIFICATION_WHATSAPP_API_URL=
NOTIFICATION_WHATSAPP_BASE_URL=https://graph.facebook.com
NOTIFICATION_WHATSAPP_API_VERSION=v20.0
NOTIFICATION_WHATSAPP_ACCESS_TOKEN=
NOTIFICATION_WHATSAPP_PHONE_NUMBER_ID=
# Optional WABA metadata for operations reference (not required by runtime HTTP dispatch)
NOTIFICATION_WHATSAPP_BUSINESS_ACCOUNT_ID=
NOTIFICATION_WHATSAPP_TEMPLATE_LANGUAGE=en
NOTIFICATION_WHATSAPP_CONNECT_TIMEOUT_MS=3000
NOTIFICATION_WHATSAPP_READ_TIMEOUT_MS=5000
NOTIFICATION_WHATSAPP_TEMPLATE_ORDER_PLACED=freshin_order_placed
NOTIFICATION_WHATSAPP_TEMPLATE_PAYMENT_SUCCESS=freshin_payment_confirmed
NOTIFICATION_WHATSAPP_TEMPLATE_PAYMENT_FAILED=freshin_payment_failed
NOTIFICATION_WHATSAPP_TEMPLATE_ORDER_DISPATCHED=freshin_order_dispatched
NOTIFICATION_WHATSAPP_TEMPLATE_ORDER_DELIVERED=freshin_order_delivered
NOTIFICATION_WHATSAPP_TEMPLATE_ORDER_CANCELLED=freshin_order_cancelled
```

### Provider & Approval Prerequisites Before Enabling Live Traffic
1. **SMS (Production):**
   - Select SMS gateway provider (e.g., MSG91 / Twilio / AWS SNS) and configure `NOTIFICATION_SMS_PROVIDER=http` with provider API URL & credentials.
   - Complete **DLT registration** (Entity ID, Sender ID / Header, and approved transactional SMS templates) if sending transactional SMS to Indian mobile numbers.
2. **WhatsApp (Production):**
   - Verified **Meta WhatsApp Business Account** (WABA), approved Business Phone Number ID, permanent System User Access Token, and `NOTIFICATION_WHATSAPP_PROVIDER=meta`. Either configure `NOTIFICATION_WHATSAPP_PHONE_NUMBER_ID` (which builds `https://graph.facebook.com/<apiVersion>/<phoneNumberId>/messages`) or supply a complete HTTPS endpoint via `NOTIFICATION_WHATSAPP_API_URL`. Both SMS and WhatsApp HTTP endpoints enforce `http`/`https` URL validation (use HTTPS in production).
   - Submit and obtain Meta approval for the **Utility / Transactional Templates** matching the configured names and body parameters:
     - `freshin_order_placed`: `{{1}}`=customer first name, `{{2}}`=order number, `{{3}}`=order total
     - `freshin_payment_confirmed`: `{{1}}`=customer first name, `{{2}}`=order number, `{{3}}`=paid amount
     - `freshin_payment_failed`: `{{1}}`=customer first name, `{{2}}`=order number
     - `freshin_order_dispatched`: `{{1}}`=customer first name, `{{2}}`=order number
     - `freshin_order_delivered`: `{{1}}`=customer first name, `{{2}}`=order number
     - `freshin_order_cancelled`: `{{1}}`=customer first name, `{{2}}`=order number

---

## 8. Verification Status Summary

| Capability | Verification Status |
|---|---|
| In-App Notifications (`V9`, Entity, Repo, REST APIs, Pagination, Isolation) | **Implemented & verified locally** against H2 + Flyway schema validation |
| Customer Channel Preferences API (`GET`/`PUT`/`PATCH /api/notifications/preferences`) | **Implemented & verified locally** against H2 + MockMvc |
| Automatic Order / Payment / Delivery / Cancel Event Hooks | **Implemented & verified locally** (including rollback & deduplication tests) |
| SMS Provider Integration | **Mock-tested & loopback HTTP adapter verified locally**; live SMS provider **not yet connected** (awaits provider account & DLT/API credentials) |
| WhatsApp Provider Integration | **Mock-tested & loopback HTTP Meta template adapter verified locally**; live WhatsApp Cloud API **not yet connected** (awaits WABA credentials & Meta template approvals) |
