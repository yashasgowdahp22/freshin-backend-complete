# Fresh.in Payment Gateway API & Integration Guide (Cashfree Sandbox Only)

> **Scope:** Standalone backend payment orchestration using **Cashfree Sandbox** (`api-version: 2025-01-01`, `https://sandbox.cashfree.com/pg`) plus preserved **Cash on Delivery (`COD`)** offline settlement.
>
> **Important Safety Notice:** This build enforces `SANDBOX`-only mode for online payments. Production/live URLs, non-`SANDBOX` environments, and embedded URL credentials are blocked at runtime (`503 SERVICE_UNAVAILABLE`). Do not configure live credentials in development or QA.

---

## 1. Architecture Summary

- **Order creation (`POST /api/orders`)** creates an order in `PENDING` state (`paymentStatus = PENDING` for online methods or `COD_PENDING` for COD). The frontend must **only** clear the customer cart after order creation succeeds.
- **Gateway orchestration (`PaymentService` + `CashfreePaymentGatewayClient`):**
  - Online payments (`UPI`, `CARD`) create a Cashfree Sandbox order (`POST /orders`, `x-api-version: 2025-01-01`) and return `paymentSessionId` + `gatewayOrderId` so the frontend can invoke Cashfree's Sandbox checkout SDK/drop-in flow.
  - Active unexpired sessions (`PENDING` / `USER_DROPPED` and `sessionExpiresAt > now`) are **reused** across duplicate or retried `POST /api/payments/initiate` calls instead of creating orphan gateway orders. Concurrent initiation requests for the same `orderId` across single or multiple backend instances are serialized via a database-backed `INITIATING` reservation under `Order` pessimistic locking (`PESSIMISTIC_WRITE`) with lease expiry and gateway-order fencing.
  - Expired or `FAILED` sessions cleanly allow creating a fresh Cashfree order/session on retry.
  - Individual provider attempts (`cf_payment_id`) are tracked in `payment_attempts` (`SUCCESS`, `FAILED`, `PENDING`, `USER_DROPPED`).
  - Failed, dropped, or pending attempts never confirm the order or mark it `PAID`.
  - Cash on Delivery (`COD` / `Cash on Delivery`) creates/reuses an offline `COD_PENDING` payment (`gatewayName = OFFLINE_COD`) without touching Cashfree and settles to `PAID` on admin delivery completion.
- **Webhook listener (`PaymentWebhookController` + `PaymentWebhookService`):**
  - Verifies raw request body HMAC-SHA256 signature (`Base64(HMAC_SHA256(timestamp + rawBody, webhookSecretOrKeySecret))`).
  - Deduplicates events in `payment_webhook_events` with stale claim recovery (`PROCESSING` lease expiry) and retries cleanly on `FAILED`.
  - Enforces authoritative transitions under `Order -> Payment` pessimistic locks:
    - Never downgrades an already `PAID` payment on out-of-order `FAILED` / `USER_DROPPED` webhooks.
    - Never confirms a `CANCELLED` order on late success webhooks; flags `PAID_NEEDS_REFUND` + `needsReconciliation = true` for Admin review while keeping restored inventory untouched.
    - Flags cross-session duplicate captures (`PAID_NEEDS_REFUND`) and amount/currency mismatches (`RECONCILIATION_REQUIRED` / `400 Bad Request`).

---

## 2. Sandbox Configuration & Environment Variables

Configure Cashfree Sandbox via environment variables (see `.env.example` and `application.properties`):

| Environment Variable | Default | Notes |
| --- | --- | --- |
| `PAYMENT_GATEWAY_PROVIDER` | *(empty)* | Set `CASHFREE` to enable Cashfree Sandbox |
| `PAYMENT_GATEWAY_ENVIRONMENT` | `SANDBOX` | Must remain `SANDBOX` (any other value throws `503`) |
| `PAYMENT_GATEWAY_KEY_ID` | *(empty)* | Cashfree Sandbox `x-client-id` (`App ID`) |
| `PAYMENT_GATEWAY_KEY_SECRET` | *(empty)* | Cashfree Sandbox `x-client-secret` (`Secret Key`) |
| `PAYMENT_GATEWAY_WEBHOOK_SECRET` | *(empty)* | Optional dedicated webhook secret; falls back to `PAYMENT_GATEWAY_KEY_SECRET` if blank |
| `CASHFREE_BASE_URL` | `https://sandbox.cashfree.com/pg` | Must be `https://sandbox.cashfree.com/...` (or `localhost`/`127.0.0.1` for local stubs) |
| `CASHFREE_API_VERSION` | `2025-01-01` | Sent in `x-api-version` header |
| `CASHFREE_CONNECT_TIMEOUT_MS` | `5000` | HTTP connect timeout (ms, minimum 1000) |
| `CASHFREE_READ_TIMEOUT_MS` | `10000` | HTTP read timeout (ms, minimum 1000) |
| `CASHFREE_SESSION_EXPIRY_MINUTES` | `30` | Default order expiry window in minutes (minimum 5) |
| `CASHFREE_DEFAULT_RETURN_URL` | *(empty)* | Optional fallback redirect URL (`http://` or `https://`) |
| `CASHFREE_DEFAULT_NOTIFY_URL` | *(empty)* | Optional webhook notify URL (`http://` or `https://`) |
| `CASHFREE_WEBHOOK_TOLERANCE_SECONDS` | `0` | Timestamp age tolerance (`0` allows delayed retries while still verifying HMAC) |
| `CASHFREE_WEBHOOK_STALE_SECONDS` | `120` | Lease duration before reclaiming a crashed `PROCESSING` webhook |

---

## 3. Customer Endpoints (`ROLE_CUSTOMER`, `Authorization: Bearer <token>`)

All customer endpoints enforce strict order ownership (`order.user.id == currentUserId`). Cross-customer access returns `403 Forbidden`; unauthenticated requests return `401 Unauthorized`.

### 3.1 Initiate / Resume Payment Session
`POST /api/payments/initiate` -> **`201 Created`**

**Request JSON (`PaymentRequestDTO`):**
```json
{
  "orderId": 42,
  "paymentMethod": "UPI",
  "upiApp": "GPay",
  "upiId": "customer@okaxis",
  "returnUrl": "http://localhost:8081/orders/42/payment-return?order_id={order_id}"
}
```
- `orderId` *(required, positive)*
- `paymentMethod` *(required)*: `"UPI"`, `"CARD"`, `"COD"`, or `"Cash on Delivery"`
- `upiApp`, `upiId`, `returnUrl`: optional (`returnUrl`, if provided, must be `http://` or `https://`)

**Response JSON (`PaymentResponseDTO`):**
```json
{
  "id": 105,
  "orderId": 42,
  "amount": 500.00,
  "currency": "INR",
  "environment": "SANDBOX",
  "paymentMethod": "UPI",
  "status": "PENDING",
  "orderStatus": "PENDING",
  "orderPaymentStatus": "PENDING",
  "upiApp": "GPay",
  "upiId": "customer@okaxis",
  "gatewayName": "CASHFREE",
  "gatewayOrderId": "cf_ord_42_ab12cd34ef56",
  "gatewayCfOrderId": "2149460581",
  "paymentSessionId": "session_sandbox_xyz_123",
  "sessionExpiresAt": "2026-12-11T17:05:00",
  "gatewayPaymentId": null,
  "verified": false,
  "verifiedAt": null,
  "needsReconciliation": false,
  "reconciliationReason": null,
  "failureReason": null,
  "attempts": [],
  "createdAt": "2026-12-11T16:35:00",
  "updatedAt": "2026-12-11T16:35:00"
}
```

### 3.2 Verify Payment Against Cashfree Sandbox
- `POST /api/payments/{paymentId}/verify` -> **`200 OK`** *(recommended path-param call for Mahesh; no request body required)*
- `POST /api/payments/verify` -> **`200 OK`** *(requires JSON body matching `PaymentVerificationRequestDTO`)*

**Required Request Body for `POST /api/payments/verify` (`PaymentVerificationRequestDTO`):**
```json
{
  "paymentId": 105,
  "gatewayOrderId": "cf_ord_42_ab12cd34ef56"
}
```
- `paymentId` *(required, non-null positive integer)*
- `gatewayOrderId` *(optional for Cashfree; validated against the payment record if supplied)*
*(Backend queries Cashfree Sandbox `GET /orders/{orderId}` and `GET /orders/{orderId}/payments` authoritatively; frontend payload cannot spoof payment success.)*

**Verification Outcomes:**
- Cashfree attempt `SUCCESS` + exact `amount` and `INR` currency match -> `Payment.status = "PAID"`, `verified = true`, `Order.status = "CONFIRMED"`, `Order.paymentStatus = "PAID"`.
- Cashfree still `ACTIVE` / attempt `PENDING` -> returns `200 OK` with `status = "PENDING"`, `verified = false`, Order remains `PENDING`.
- `FAILED` / `USER_DROPPED` / `EXPIRED` -> updates `Payment` and `attempts`; Order stays unconfirmed (`PENDING` / `FAILED`) so the customer can retry.
- Amount or currency mismatch -> returns **`400 Bad Request`**, sets `needsReconciliation = true`, never marks `PAID`.

### 3.3 Query Payment & Order Payments
- `GET /api/payments/{paymentId}` -> **`200 OK`** *(returns persisted DB state + `attempts`)*
- `GET /api/payments/{paymentId}/status?sync=false` -> **`200 OK`** *(set `sync=true` to trigger authoritative Cashfree status sync before returning `PaymentResponseDTO`)*
- `GET /api/payments/order/{orderId}` -> **`200 OK`** *(list of `PaymentResponseDTO` newest first, each with its `attempts`)*

---

## 4. Webhook Endpoint (`Cashfree -> Backend`)

`POST /api/payments/webhooks/cashfree` -> **`200 OK`** *(public endpoint protected by HMAC signature verification)*

- **Required Headers:**
  - `x-webhook-timestamp`: Unix epoch milliseconds or seconds string
  - `x-webhook-signature`: `Base64(HMAC_SHA256(x-webhook-timestamp + rawRequestBody, secret))`
  - Optional: `x-idempotency-key` *(used when supplied as `cf_idem_<value>`; otherwise the backend deterministically derives a SHA-256 `eventId` from event fields / raw body)*
- **Important:** Signature is computed strictly over the **exact raw UTF-8 request body** (`StreamUtils.copyToByteArray`), never re-serialized JSON.
- **Responses:**
  - `200 OK`: `{"status":"PROCESSED","eventId":"...","eventType":"...","gatewayOrderId":"...","gatewayPaymentId":"..."}` or `status = "DUPLICATE_IGNORED"` / `"IGNORED"`
  - `401 Unauthorized`: invalid, missing, tampered, or expired signature
  - `409 Conflict`: identical event is currently `PROCESSING` on another worker
  - `400 Bad Request`: malformed JSON or amount/currency mismatch (`RECONCILIATION_REQUIRED` audit row persisted)

---

## 5. Admin Endpoints (`ROLE_ADMIN`, `Authorization: Bearer <admin_token>`)

Customers receive **`403 Forbidden`** on all `/api/admin/payments/**` routes.

- `GET /api/admin/payments` -> **`200 OK`**
  - Optional query params: `status` (`PENDING`, `PAID`, `FAILED`, `USER_DROPPED`, `EXPIRED`, `COD_PENDING`), `needsReconciliation` (`true`/`false`), `orderId` (`Long`)
- `GET /api/admin/payments/{paymentId}` -> **`200 OK`** (`PaymentResponseDTO` with full `attempts`)
- `GET /api/admin/payments/order/{orderId}` -> **`200 OK`** (`List<PaymentResponseDTO>`)
- `GET /api/admin/payments/webhooks` -> **`200 OK`** (`List<PaymentWebhookEventResponseDTO>`; optional query param `gatewayOrderId`)

---

## 6. Status & Error Reference

### Order & Payment Statuses
- **Payment `status`:** `PENDING`, `PAID`, `FAILED`, `USER_DROPPED`, `EXPIRED`, `COD_PENDING`
- **Attempt `status`:** `SUCCESS`, `FAILED`, `PENDING`, `USER_DROPPED`
- **Order `paymentStatus`:** `PENDING`, `PAID`, `FAILED`, `COD_PENDING`, `PAID_NEEDS_REFUND`

### Standard Error Shape (`GlobalExceptionHandler`)
Errors return `ApiErrorResponse`:
```json
{
  "timestamp": "2026-12-11T16:40:00",
  "status": 503,
  "error": "Service Unavailable",
  "message": "Online payment gateway is not configured; supply PAYMENT_GATEWAY_* environment variables or select Cash on Delivery",
  "path": "/api/payments/initiate"
}
```
Common HTTP status codes:
- `400`: Invalid input, cancelled order payment attempt, COD verify attempt, or gateway amount/currency mismatch
- `401`: Unauthenticated request or invalid webhook signature
- `403`: Accessing another customer's payment/order or Customer calling Admin endpoint
- `404`: Order or Payment not found
- `409`: Order already paid, or webhook event currently `PROCESSING`
- `502`: Cashfree upstream HTTP error (`429`/`5xx`) or communication error
- `503`: Online gateway unconfigured, non-`SANDBOX` mode configured, or live Cashfree URL blocked
- `504`: Cashfree API request timed out

---

## 7. Frontend Integration Checklist (For Mahesh)

1. Call `POST /api/orders` with `paymentMethod` (`UPI`, `CARD`, or `COD`). Keep checkout pending if order creation fails; clear cart **only** after `POST /api/orders` returns `201`.
2. For `COD`, show confirmation immediately (`paymentMethod = COD`, `paymentStatus = COD_PENDING`); do not call `/verify`.
3. For `UPI` or `CARD`:
   - Call `POST /api/payments/initiate` with `{"orderId": <id>, "paymentMethod": "UPI" | "CARD"}`.
   - Use `paymentSessionId` from the response to launch Cashfree JS/React Native Sandbox SDK (`mode: "sandbox"`).
   - Never treat frontend checkout dismissal or redirect alone as paid.
   - Upon return/callback (or "Check Payment Status"), call `POST /api/payments/{paymentId}/verify` or `GET /api/payments/{paymentId}/status?sync=true`.
   - Only show payment confirmation when `verified === true && status === "PAID"`.
   - If `status === "PENDING"`, keep the UI in pending/awaiting confirmation and allow polling `/status?sync=true`.
   - If `status === "FAILED"` or `"USER_DROPPED"`, allow retrying via `POST /api/payments/initiate` for the same `orderId`.
4. Real live Cashfree Sandbox verification against `https://sandbox.cashfree.com/pg` requires supplying sandbox keys via environment variables (`PAYMENT_GATEWAY_KEY_ID`, `PAYMENT_GATEWAY_KEY_SECRET`); automated backend tests verify HTTP/webhook contracts against local stubs with zero cost.
