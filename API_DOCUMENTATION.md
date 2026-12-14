# Fresh.in REST API Documentation (Customer & Admin Portals)

**Base URL (Local Default):** `http://localhost:8080`
**Swagger UI:** `http://localhost:8080/swagger-ui/index.html`
**OpenAPI Specs:** `/v3/api-docs`, `/v3/api-docs/customer-and-public`, `/v3/api-docs/admin-portal`

---

## 1. Authentication & Bearer Token Passing

### Customer Registration / Login

- Register via `POST /api/auth/register`.
- Login via `POST /api/auth/login`.
- Login accepts email or 10-digit mobile in `emailOrMobile`.

### Admin Login

- Login via `POST /api/admin/auth/login`.
- Requires an account with the `ADMIN` role.
- Non-admin users receive `403 Forbidden`.

### Sending Authenticated Requests

Attach the JWT returned in `token` on every protected request:

```http
Authorization: Bearer <your_jwt_token>
Content-Type: application/json
```

### Secure JWT Logout & Revocation

- Customer logout: `POST /api/auth/logout`.
- Admin logout: `POST /api/admin/auth/logout`.
- Both endpoints require a valid authenticated JWT.
- The current token is revoked during logout.
- Reusing a revoked token returns `401 Unauthorized`.
- Logging in again issues a fresh valid JWT.
- **After password reset:** `users.token_version` increments atomically so all previously issued JWTs for that account return `401 Unauthorized` (existing pre-V4 JWTs without a `tokenVersion` claim are treated as version `0`).
- Revocation is stored using a SHA-256 token hash; the raw JWT is not stored in the revocation table.

### Ownership Guarantee

All customer resources (`/api/profile`, `/api/cart/**`, `/api/wishlist/**`, `/api/addresses/**`, `/api/orders/**`, `/api/payments/**`) derive user identity strictly from the verified JWT principal. Client-supplied user IDs are ignored or unaccepted for ownership.

---

## 2. Standard Error Responses (`ApiErrorResponse`)

All errors return a uniform JSON body without stack traces, SQL constraint details, passwords, or JWT secrets.

### Standard Error (`401`, `403`, `404`, `405`, `409`, `415`, `500`, `503`)

```json
{
  "timestamp": "2026-12-05T12:40:00.123",
  "status": 404,
  "error": "Not Found",
  "message": "Order not found",
  "path": "/api/orders/999"
}
```

### Bean / Parameter Validation Error (`400 Bad Request`)

```json
{
  "timestamp": "2026-12-05T12:40:00.123",
  "status": 400,
  "error": "Bad Request",
  "message": "Enter a valid email address",
  "path": "/api/auth/register",
  "validationErrors": {
    "email": "Enter a valid email address",
    "mobile": "Mobile number must be a valid 10-digit Indian mobile number"
  }
}
```

| HTTP Status                  | Meaning                                                                                                                                                     |
| ---------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `400 Bad Request`            | Bean validation failure, malformed JSON, invalid parameter/enum, negative stock, expired/ineligible coupon, wrong subcategory                               |
| `401 Unauthorized`           | Missing/expired/invalid/revoked JWT, blocked user account, invalid login credentials, wrong current password                                                |
| `403 Forbidden`              | Insufficient role (e.g. `CUSTOMER` hitting `/api/admin/**`), non-owner accessing another customer's order/payment/delivery                                  |
| `404 Not Found`              | Resource missing or not owned by caller (address, order)                                                                                                    |
| `405 Method Not Allowed`     | Unsupported HTTP verb on route                                                                                                                              |
| `409 Conflict`               | Duplicate email/mobile/code/listing, cross-market cart conflict, insufficient stock at checkout, FK in-use on delete, invalid order cancellation/transition, already-used reset token (`TOKEN_USED`) |
| `410 Gone`                   | Expired password reset token (`TOKEN_EXPIRED`)                                                                                                                                              |
| `415 Unsupported Media Type` | Missing `application/json` or `multipart/form-data` content type                                                                                                                            |
| `429 Too Many Requests`      | Password reset resend cooldown active (`RATE_LIMITED`, includes `Retry-After` header and `retryAfterSeconds`)                                                                              |
| `500 Internal Server Error`  | Unhandled server error (returns generic safe message only)                                                                                                  |
| `502 Bad Gateway`            | Cashfree upstream HTTP error (`429`/`5xx`), communication error, or malformed upstream recovery metadata                                                    |
| `503 Service Unavailable`    | Online `UPI`/`CARD` payment requested while `PAYMENT_GATEWAY_*` environment variables are unconfigured or non-`SANDBOX` mode is configured                  |
| `504 Gateway Timeout`        | Cashfree Sandbox API request timed out (connection or read timeout)                                                                                         |

---

## 3. Core Workflows (Frontend Integration Guide)

### 3.1 Catalog Filtering, Search, Sorting & Pagination (`GET /api/products`)

- **Pagination:** Zero-based `page` (default `0`, min `0`) and `size` (default `20`, range `1..100`). Response wraps items in `PagedResponseDTO<ProductResponseDTO>` (`content`, `page`, `size`, `totalElements`, `totalPages`, `hasMore`).
- **Market Scoping:** Pass `marketId`. When omitted, the backend selects the first active market (returning an empty page `200 OK` if no markets exist).
- **Virtual Category Filters (`category`):** Supports `"All"` / `"All Products"`, `"Seasonal Fruits"`, `"Organic Fruits"`, `"Imported Fruits"`, `"Organic Vegetables"`, `"Seasonal Vegetables"`, `"Best Sellers & Offers"`, or any exact `Category.name`, `Category.groupName`, or `Subcategory.name`.
- **Search (`q` or `search`):** Multi-token bidirectional stemming across product `name`, `variety`, `originRegion`, `description`, `tags`, `category`, `subcategory`, and `supplier.name` (e.g., `strawberry` matches `Organic Strawberries` and `apples` matches `Red Apple`).
- **Sort (`sort`):** `featured` (default), `price-asc` / `price_asc`, `price-desc` / `price_desc`, `rating`, `bestseller` / `popular`.

### 3.2 Cart, Checkout Preview & Transactional Checkout

1. `POST /api/cart/items` checks listing/product/market active state, enforces single-market cart (`409` if cart already contains items from another market), and verifies stock quantity.
2. `POST /api/orders/preview` computes authoritative DB `subtotal`, threshold-based `deliveryFee` (`StoreSettings`), coupon `discountAmount`, and `totalAmount`.
3. `POST /api/orders` locks all cart `VendorListing` rows in ascending ID order (`PESSIMISTIC_WRITE`) and optional `Coupon` (`PESSIMISTIC_WRITE`), re-validates stock/coupon eligibility, snapshots delivery address and line items, deducts stock and writes `InventoryMovement(ORDER_DEDUCTION)`, records `OrderStatusHistory` and `OrderDelivery(UNASSIGNED)`, clears cart, and creates initial `Payment(COD_PENDING)` if `paymentMethod` is `COD`. Client-supplied prices/totals are never accepted.

### 3.3 Order Cancellation & Admin State Machine

- **Customer Cancellation (`POST /api/orders/{id}/cancel`):** Allowed only in `PENDING` or `CONFIRMED` (`409` once `PROCESSING`, `PACKED`, `OUT_FOR_DELIVERY`, `DELIVERED`, or `CANCELLED`). Atomically restores listing stock (`ORDER_RESTORE`) and decrements redeemed coupon usage.
- **Admin Transitions (`PATCH /api/admin/orders/{id}/status`):**
  - `PENDING` → `CONFIRMED | PROCESSING | PACKED | OUT_FOR_DELIVERY | CANCELLED`
  - `CONFIRMED` → `PROCESSING | PACKED | OUT_FOR_DELIVERY | CANCELLED`
  - `PROCESSING` → `PACKED | OUT_FOR_DELIVERY | CANCELLED`
  - `PACKED` → `OUT_FOR_DELIVERY | DELIVERED | CANCELLED`
  - `OUT_FOR_DELIVERY` → `DELIVERED | CANCELLED`
  - `DELIVERED` / `CANCELLED` → terminal (`400` on further transitions).

### 3.4 Image Upload & Serving

- Admin uploads via `POST /api/admin/images/upload` (Base64 JSON) or `POST /api/admin/images/upload-file` (`multipart/form-data` field `file`).
- Binary magic bytes are verified (`PNG`, `JPEG`, `WEBP`, `GIF`, max `5 MB`; SVG rejected).
- Returns `{ "imageUrl": "/uploads/<uuid>.<ext>" }`, readable publicly via `GET /uploads/<uuid>.<ext>`.

### 3.5 Payment Gateway Status (Cashfree Sandbox via `PaymentGatewayClient`)

- **Cash on Delivery (`COD`):** Fully supported offline. `COD_PENDING` settles to `PAID` on `DELIVERED` regardless of online gateway configuration.
- **Online `UPI` / `CARD` (Cashfree Sandbox):** Uses provider-neutral `PaymentGatewayClient` (`CashfreePaymentGatewayClient` when `PAYMENT_GATEWAY_PROVIDER=CASHFREE`). Live mode is blocked; only `SANDBOX` is allowed. When gateway env variables are unset, `POST /api/payments/initiate` and verification return `503 Service Unavailable`.
- **Sessions, Attempts & Webhooks:** Reuses active unexpired sessions, issues new sessions after failure/expiry, records every gateway `cf_payment_id` attempt separately in `payment_attempts`, verifies raw-body Base64 HMAC-SHA256 Cashfree webhook signatures, deduplicates events in `payment_webhook_events`, and flags late/duplicate successes as `PAID_NEEDS_REFUND` / `needsReconciliation=true` without re-confirming cancelled orders.

---

## 4. Public & Customer Portal APIs

### 4.1 Auth & Profile

#### `POST /api/auth/register`

- **Purpose:** Register a new customer account (`CUSTOMER` role) and return a JWT.
- **Auth / Role:** Public (no token required).
- **Request Body (`RegisterRequestDTO`):**

```json
{
  "fullName": "Neha Kapoor",
  "email": "neha@fresh.in",
  "mobile": "9876543210",
  "password": "Password12",
  "preferredMarketId": 1,
  "themePreference": "LIGHT"
}
```

- **Success (`201 Created` - `LoginResponseDTO`):**

```json
{
  "token": "eyJhbGciOiJIUzI1NiJ9...",
  "tokenType": "Bearer",
  "expiresAt": "2026-12-06T07:20:00Z",
  "userId": 12,
  "fullName": "Neha Kapoor",
  "email": "neha@fresh.in",
  "mobile": "9876543210",
  "role": "CUSTOMER",
  "preferredMarketId": 1,
  "profile": {
    "id": 12,
    "fullName": "Neha Kapoor",
    "email": "neha@fresh.in",
    "mobile": "9876543210",
    "preferredMarketId": 1,
    "preferredMarketCode": "HYD",
    "preferredMarketLabel": "Hyderabad, Telangana",
    "preferredPaymentMethod": "UPI",
    "upiId": null,
    "themePreference": "LIGHT",
    "status": "ACTIVE",
    "roles": ["CUSTOMER"]
  }
}
```

- **Errors:** `400` validation failure; `404` market not found; `409` duplicate email/mobile.

#### `POST /api/auth/login`

- **Purpose:** Authenticate customer via email or 10-digit mobile.
- **Auth / Role:** Public.
- **Request Body (`LoginRequestDTO`):** Accepts `emailOrMobile`, `identifier`, or `email`.

```json
{
  "emailOrMobile": "neha@fresh.in",
  "password": "Password12"
}
```

- **Success (`200 OK` - `LoginResponseDTO`):** Same payload structure as `/api/auth/register`.
- **Errors:** `400` missing fields; `401` invalid credentials or inactive/blocked account.

#### `POST /api/auth/logout`

- **Purpose:** Securely log out the authenticated customer by revoking the current JWT.
- **Auth / Role:** Required (`CUSTOMER`).
- **Request:** No body required. Send the current JWT using `Authorization: Bearer <token>`.
- **Success (`200 OK`):** `{ "loggedOut": true, "timestamp": "2026-12-05T12:40:00Z" }`.
- **After logout:** Reusing the revoked JWT returns `401 Unauthorized`. A fresh login issues a new valid JWT.

#### `GET /api/auth/me`

- **Purpose:** Fetch the currently authenticated user profile from JWT.
- **Auth / Role:** Required (`CUSTOMER` or `ADMIN`).
- **Success (`200 OK` - `UserResponseDTO`):** Profile object with `roles`.
- **Errors:** `401` unauthenticated.

#### `POST /api/auth/change-password`

- **Purpose:** Change authenticated user's password after verifying current BCrypt password.
- **Auth / Role:** Required (`CUSTOMER` or `ADMIN`).
- **Request Body (`ChangePasswordRequestDTO`):**

```json
{
  "currentPassword": "Password12",
  "newPassword": "NewPassword99"
}
```

- **Success (`200 OK`):** `{ "message": "Password changed successfully", "updatedAt": "2026-12-05T12:40:00Z" }`.
- **Errors:** `400` weak/identical password; `401` wrong current password.

#### `POST /api/auth/forgot-password`

- **Purpose:** Request a customer password reset email (15-minute single-use token, 60-second resend cooldown, SHA-256 hashed at rest).
- **Auth / Role:** Public (no token required).
- **Request Body (`ForgotPasswordRequestDTO`):**

```json
{
  "email": "neha@fresh.in"
}
```

- **Success (`200 OK`):** Always returns a uniform response regardless of whether the email exists, lacks the `CUSTOMER` role, or encounters an SMTP delivery failure:

```json
{
  "message": "If an account matches that email address, password reset instructions have been sent.",
  "expiresInMinutes": 15,
  "cooldownSeconds": 60
}
```

- **Errors:** `400` invalid email format; `429 Too Many Requests` (`code: "RATE_LIMITED"`, `retryAfterSeconds`, `Retry-After` header) if requested again within 60 seconds.

#### `POST /api/auth/verify-reset-token`

- **Purpose:** Validate a customer password reset token before rendering the new-password form.
- **Auth / Role:** Public.
- **Request Body (`VerifyResetTokenRequestDTO`):** `{ "token": "<raw_reset_token>" }`.
- **Success (`200 OK`):** `{ "valid": true, "expiresAt": "2026-12-05T12:55:00", "expiresInMinutes": 15 }`.
- **Errors:** `400` (`TOKEN_INVALID`, including admin-portal tokens); `409` (`TOKEN_USED`); `410` (`TOKEN_EXPIRED`).

#### `POST /api/auth/reset-password`

- **Purpose:** Complete customer password reset, consume the single-use token, update BCrypt password, and increment `users.token_version` to invalidate prior JWT sessions.
- **Auth / Role:** Public.
- **Request Body (`ResetPasswordRequestDTO`):**

```json
{
  "token": "<raw_reset_token>",
  "newPassword": "NewPassword99"
}
```

- **Success (`200 OK`):** `{ "message": "Password has been reset successfully. Please sign in with your new password.", "resetAt": "2026-12-05T12:45:00Z" }`.
- **Errors:** `400` validation failure or `TOKEN_INVALID`; `409` (`TOKEN_USED`); `410` (`TOKEN_EXPIRED`).

#### `GET /api/profile`

- **Purpose:** Get authenticated user profile.
- **Auth / Role:** Required (`CUSTOMER` or `ADMIN`).
- **Success (`200 OK` - `UserResponseDTO`):** Same profile shape as `profile` in `LoginResponseDTO`.

#### `PUT /api/profile` & `PATCH /api/profile`

- **Purpose:** Update profile details and preferences for the authenticated user.
- **Auth / Role:** Required (`CUSTOMER` or `ADMIN`).
- **Request Body (`ProfileUpdateRequestDTO`):**

```json
{
  "fullName": "Neha K.",
  "preferredMarketId": 2,
  "preferredPaymentMethod": "UPI",
  "upiId": "neha@oksbi",
  "themePreference": "DARK"
}
```

- **Success (`200 OK` - `UserResponseDTO`):** Updated user profile.
- **Errors:** `400` invalid UPI/payment method/theme; `404` market not found; `409` duplicate email/mobile.

---

### 4.2 Public Catalog (Markets, Categories, Products)

#### `GET /api/markets`

- **Purpose:** List active delivery markets (pass `?includeInactive=true` only with an `ADMIN` JWT).
- **Auth / Role:** Public (`ADMIN` if `includeInactive=true`).
- **Query Params:** `includeInactive` (boolean, default `false`).
- **Success (`200 OK` - `List<MarketResponseDTO>`):**

```json
[
  {
    "id": 1,
    "code": "HYD",
    "name": "Hyderabad",
    "label": "Hyderabad, Telangana",
    "hubName": "Gudimalkapur & Bowenpally Mandi",
    "city": "Hyderabad",
    "state": "Telangana",
    "pincode": "500009",
    "active": true,
    "hub": true
  }
]
```

- **Errors:** `401`/`403` if non-admin requests `includeInactive=true`.

#### `GET /api/markets/{id}`

- **Purpose:** Fetch single market details.
- **Auth / Role:** Public.
- **Success (`200 OK` - `MarketResponseDTO`):** Single market object.
- **Errors:** `404` market not found.

#### `GET /api/categories`

- **Purpose:** List enabled categories with active subcategories and active product counts.
- **Auth / Role:** Public.
- **Success (`200 OK` - `List<CategoryResponseDTO>`):**

```json
[
  {
    "id": 1,
    "name": "Fruits",
    "groupName": "Fresh Produce",
    "description": "Farm-fresh seasonal, organic, and imported fruits",
    "imageUrl": null,
    "enabled": true,
    "productCount": 14,
    "subcategories": [
      {
        "id": 1,
        "name": "Organic Fruits",
        "description": "Certified organic orchard fruits",
        "enabled": true,
        "categoryId": 1,
        "categoryName": "Fruits"
      }
    ]
  }
]
```

#### `GET /api/categories/{id}` & `GET /api/categories/{id}/subcategories`

- **Purpose:** Fetch category by ID or list its enabled subcategories.
- **Auth / Role:** Public.
- **Success (`200 OK`):** `CategoryResponseDTO` or `List<SubcategoryResponseDTO>`.
- **Errors:** `404` category not found.

#### `GET /api/products`

- **Purpose:** Paginated market-scoped product catalog with search, category/subcategory filters, and sorting.
- **Auth / Role:** Public.
- **Query Params:** `marketId` (Long), `category` (String), `subcategory` (String), `q` or `search` (String), `sort` (`featured|price-asc|price-desc|rating|bestseller`, default `featured`), `page` (`>= 0`, default `0`), `size` (`1..100`, default `20`).
- **Success (`200 OK` - `PagedResponseDTO<ProductResponseDTO>`):**

```json
{
  "content": [
    {
      "id": 5,
      "name": "Organic Strawberries",
      "variety": "Sweet Charlie",
      "originRegion": "Mahabaleshwar",
      "categoryId": 1,
      "categoryName": "Fruits",
      "subcategoryId": 2,
      "subcategoryName": "Organic Fruits",
      "featured": true,
      "organic": true,
      "active": true,
      "marketId": 1,
      "marketCode": "HYD",
      "marketLabel": "Hyderabad, Telangana",
      "price": 180.0,
      "originalPrice": 220.0,
      "unit": "250 g",
      "discountLabel": "18% OFF",
      "stockQuantity": 20,
      "availabilityStatus": "IN_STOCK",
      "soldCount": 0,
      "vendors": [
        {
          "id": 11,
          "productId": 5,
          "supplierId": 2,
          "supplierName": "Mahabaleshwar Farms",
          "marketId": 1,
          "price": 180.0,
          "originalPrice": 220.0,
          "unit": "250 g",
          "stockQuantity": 20,
          "lowStockThreshold": 5,
          "available": true,
          "availabilityStatus": "IN_STOCK"
        }
      ]
    }
  ],
  "page": 0,
  "size": 20,
  "totalElements": 1,
  "totalPages": 1,
  "hasMore": false
}
```

- **Errors:** `400` out-of-range `page`/`size` or inactive `marketId`; `404` unknown `marketId`.

#### `GET /api/products/{id}`

- **Purpose:** Fetch single product detail, market/all vendor offers and sold count.
- **Auth / Role:** Public.
- **Query Params:** `marketId` (optional).
- **Success (`200 OK` - `ProductResponseDTO`):** Detailed product object.
- **Errors:** `404` product not found.

---

### 4.3 Shopping Cart & Wishlist

#### `GET /api/cart`

- **Purpose:** Retrieve current customer cart with DB-computed subtotals and savings.
- **Auth / Role:** Required (`CUSTOMER`).
- **Success (`200 OK` - `CartResponseDTO`):**

```json
{
  "id": 3,
  "marketId": 1,
  "marketCode": "HYD",
  "marketName": "Hyderabad, Telangana",
  "items": [
    {
      "id": 9,
      "vendorListingId": 11,
      "productId": 5,
      "productName": "Organic Strawberries",
      "supplierId": 2,
      "supplierName": "Mahabaleshwar Farms",
      "imageUrl": "/uploads/strawberries.png",
      "unit": "250 g",
      "unitPrice": 180.0,
      "originalPrice": 220.0,
      "quantity": 2,
      "subtotal": 360.0,
      "stockQuantity": 20,
      "available": true,
      "organic": true
    }
  ],
  "totalItems": 2,
  "subtotal": 360.0,
  "totalSavings": 80.0,
  "totalAmount": 360.0
}
```

#### `POST /api/cart/items`

- **Purpose:** Add or increment a vendor listing (or product resolved to market) in the cart.
- **Auth / Role:** Required (`CUSTOMER`).
- **Request Body (`CartItemRequestDTO`):** Provide `vendorListingId` (or `listingId`) OR `productId` (+ optional `marketId`).

```json
{
  "vendorListingId": 11,
  "quantity": 1
}
```

- **Success (`201 Created` - `CartResponseDTO`):** Updated cart.
- **Errors:** `400` unavailable or exceeds stock; `404` listing/product not found; `409` cross-market cart conflict.

#### `PUT /api/cart/items/{itemId}` & `PATCH /api/cart/items/{itemId}`

- **Purpose:** Update line-item quantity (`0` removes item; `1..1000`).
- **Auth / Role:** Required (`CUSTOMER`).
- **Request Body (`CartItemUpdateRequestDTO`):** `{ "quantity": 3 }`
- **Success (`200 OK` - `CartResponseDTO`):** Updated cart.
- **Errors:** `400` stock exceeded or negative quantity; `404` owned cart item not found.

#### `DELETE /api/cart/items/{itemId}` & `DELETE /api/cart`

- **Purpose:** Remove a single cart item or clear the entire cart.
- **Auth / Role:** Required (`CUSTOMER`).
- **Success (`200 OK` - `CartResponseDTO`):** Updated/empty cart.

#### Wishlist APIs

`GET /api/wishlist`, `POST /api/wishlist`, `DELETE /api/wishlist/{productId}`, `GET /api/wishlist/check/{productId}`

- **Purpose:** List, add (idempotent), remove, or check wishlist products for the customer.
- **Auth / Role:** Required (`CUSTOMER`).
- **POST Request (`WishlistRequestDTO`):** `{ "productId": 5 }`
- **Responses (`200`/`201`):** `List<WishlistResponseDTO>`, `WishlistResponseDTO`, `{ "removed": true, "productId": 5 }`, `{ "inWishlist": true }`.
- **Errors:** `400` inactive product; `404` product not found.

---

### 4.4 Addresses

#### Address APIs

`GET /api/addresses`, `GET /api/addresses/{id}`, `POST /api/addresses`, `PUT /api/addresses/{id}`, `PATCH /api/addresses/{id}/default`, `DELETE /api/addresses/{id}`

- **Purpose:** Full customer address book CRUD with atomic default switching.
- **Auth / Role:** Required (`CUSTOMER`).
- **POST/PUT Request (`AddressRequestDTO`):**

```json
{
  "fullName": "Neha Kapoor",
  "mobileNumber": "9876543210",
  "houseNo": "402",
  "streetArea": "Hitech City",
  "city": "Hyderabad",
  "state": "Telangana",
  "pinCode": "500081",
  "instructions": "Leave with security",
  "label": "Home",
  "isDefault": true
}
```

- **Success (`200`/`201` - `AddressResponseDTO` or `{ "deleted": true, "id": 4 }`):**

```json
{
  "id": 4,
  "fullName": "Neha Kapoor",
  "mobileNumber": "9876543210",
  "houseNo": "402",
  "streetArea": "Hitech City",
  "city": "Hyderabad",
  "state": "Telangana",
  "pinCode": "500081",
  "instructions": "Leave with security",
  "label": "Home",
  "isDefault": true
}
```

- **Errors:** `400` validation error (10-digit Indian mobile, 6-digit PIN); `404` address not found/not owned.

---

### 4.5 Coupons, Checkout, Orders & Payments

#### `GET /api/coupons`

- **Purpose:** List currently active, valid-window coupons for display.
- **Auth / Role:** Public.
- **Success (`200 OK` - `List<CouponResponseDTO>`):** Array of active coupons (`code`, `discountType`, `discountValue`, `minimumOrderValue`, `maximumDiscount`, `requiresOrganic`, `expiryDate`, etc.).

#### `POST /api/coupons/validate`

- **Purpose:** Validate a coupon code against the customer's current cart and compute discount preview.
- **Auth / Role:** Required (`CUSTOMER`).
- **Request (`CouponValidationRequestDTO`):** `{ "code": "BERRY20" }`
- **Success (`200 OK` - `CouponValidationResponseDTO`):**

```json
{
  "valid": true,
  "code": "BERRY20",
  "discountType": "PERCENT",
  "discountValue": 20.0,
  "discountAmount": 36.0,
  "finalPayable": 184.0,
  "message": "Coupon applied successfully"
}
```

- **Errors:** `400` empty cart or blank code. Ineligible coupon returns `200 OK` with `"valid": false` and an explanatory `message`.

#### `POST /api/orders/preview`

- **Purpose:** Compute server-side checkout breakdown (subtotal, delivery fee, threshold, optional coupon discount, payable total) before placing an order.
- **Auth / Role:** Required (`CUSTOMER`).
- **Input:** Query `?couponCode=BERRY20` or optional JSON body `{ "code": "BERRY20" }`.
- **Success (`200 OK` - `CheckoutPreviewResponseDTO`):**

```json
{
  "marketId": 1,
  "marketCode": "HYD",
  "marketName": "Hyderabad, Telangana",
  "items": [],
  "totalQuantity": 1,
  "subtotal": 180.0,
  "deliveryFee": 40.0,
  "freeDeliveryThreshold": 300.0,
  "discountAmount": 36.0,
  "totalAmount": 184.0,
  "couponCode": "BERRY20",
  "couponValid": true,
  "couponMessage": "Coupon applied successfully"
}
```

- **Errors:** `400` empty cart.

#### `POST /api/orders`

- **Purpose:** Atomically place an order from the customer's cart.
- **Auth / Role:** Required (`CUSTOMER`).
- **Optional Header:** `Idempotency-Key` (up to 128 chars; safe duplicate checkout retry returns `200 OK` with the previously created order, whereas reusing the key with a different cart/address/coupon/payment payload returns `409 Conflict`).
- **Request (`OrderRequestDTO`):** `paymentMethod` in `UPI | CARD | COD | Cash on Delivery`.

```json
{
  "addressId": 4,
  "couponCode": "BERRY20",
  "paymentMethod": "COD"
}
```

- **Success (`201 Created` or `200 OK` on idempotent replay - `OrderResponseDTO`):** Full order snapshot with `orderNumber`, `subtotal`, `deliveryFee`, `discountAmount`, `totalAmount`, `status`, `paymentStatus`, delivery snapshot fields, `items[]`, `delivery`, and `statusHistory[]`.
- **Errors:** `400` empty cart / invalid coupon / unavailable item; `404` owned address missing; `409` insufficient stock or mismatched idempotency replay.

#### `GET /api/orders`, `GET /api/orders/{id}`, `GET /api/orders/{id}/delivery`

- **Purpose:** View customer order history, order detail snapshot, or live delivery tracking.
- **Auth / Role:** Required (`CUSTOMER`).
- **Success (`200 OK`):** `List<OrderResponseDTO>`, `OrderResponseDTO`, or `OrderDeliveryResponseDTO`.
- **Errors:** `403`/`404` if not owner or not found.

#### `POST /api/orders/{id}/cancel`

- **Purpose:** Cancel customer's own order (`PENDING` or `CONFIRMED` only) and restore stock and coupon usage.
- **Auth / Role:** Required (`CUSTOMER`).
- **Request (`OrderCancelRequestDTO`, optional):** `{ "reason": "Ordered by mistake" }`
- **Success (`200 OK` - `OrderResponseDTO`):** Order with `status: "CANCELLED"`.
- **Errors:** `404` not found/not owned; `409` already `PROCESSING`/`PACKED`/`OUT_FOR_DELIVERY`/`DELIVERED`/`CANCELLED`.

#### `POST /api/payments/initiate`

- **Purpose:** Initiate `COD` (`COD_PENDING`) or create/reuse a Cashfree Sandbox payment session (`payment_session_id`) for an existing Fresh.in order.
- **Auth / Role:** Required (`CUSTOMER`, owner only).
- **Request (`PaymentRequestDTO`):** `returnUrl` is optional in the DTO for compatibility; when creating a Cashfree order, the backend uses server-configured `CASHFREE_DEFAULT_RETURN_URL` so ambiguous retry payloads remain deterministic and idempotent.

```json
{
  "orderId": 25,
  "paymentMethod": "UPI",
  "upiApp": "GPay",
  "upiId": null,
  "returnUrl": "http://localhost:8081/payment-status"
}
```

- **Success (`201 Created` - `PaymentResponseDTO`):** Returns `paymentSessionId`, `gatewayOrderId`, `gatewayCfOrderId`, `sessionExpiresAt`, `currency`, `environment`, `status`, `needsReconciliation`, `orderStatus`, `orderPaymentStatus`, and `attempts[]`. See [docs/PAYMENT_GATEWAY_INTEGRATION.md](./docs/PAYMENT_GATEWAY_INTEGRATION.md) for detailed gateway status and webhook error handling.
- **Errors:** `400` cancelled order; `403` non-owner; `404` order missing; `409` order already paid; `502` malformed upstream recovery metadata / provider HTTP failure; `503` online method requested when gateway credentials are unconfigured or non-sandbox; `504` Cashfree request timeout.

#### `POST /api/payments/verify`, `POST /api/payments/{paymentId}/verify`

- **Purpose:** Trigger authoritative backend payment verification against Cashfree (`GET /pg/orders/{order_id}` + `GET /pg/orders/{order_id}/payments`) — client-supplied success/failure status is ignored in Cashfree mode. Preserves legacy HMAC verification when configured with a generic HMAC test provider.
- **Auth / Role:** Required (`CUSTOMER`, owner only).
- **Verify Request (`PaymentVerificationRequestDTO`):** `{ "paymentId": 11, "gatewayOrderId": "cf_ord_25_..." }` (`gatewayPaymentId` and `gatewaySignature` are optional for Cashfree server-side verification).
- **Success (`200 OK` - `PaymentResponseDTO`):** Updated payment record with persisted `attempts[]` and updated `orderStatus` / `orderPaymentStatus`. Idempotent if already verified by webhook.
- **Errors:** `400` gateway order/amount/currency mismatch or COD payment; `403` non-owner; `502` gateway communication failure.

#### `GET /api/payments/order/{orderId}`, `GET /api/payments/{paymentId}`, `GET /api/payments/{paymentId}/status`

- **Purpose:** Retrieve payment records (`attempts[]` included) or check payment status (`?sync=true` performs live Cashfree status synchronization).
- **Auth / Role:** Required (`CUSTOMER`, owner only).

#### `POST /api/payments/webhooks/cashfree`

- **Purpose:** Public server-to-server webhook endpoint for Cashfree events (`PAYMENT_SUCCESS_WEBHOOK`, `PAYMENT_FAILED_WEBHOOK`, `PAYMENT_USER_DROPPED_WEBHOOK`). Always verifies `Base64(HMAC-SHA256(secret, x-webhook-timestamp + rawBody))` against `x-webhook-signature`, supports legitimate delayed webhook retries (`CASHFREE_WEBHOOK_TOLERANCE_SECONDS=0` default), claims and deduplicates events via `payment_webhook_events.event_id`, allows retries of `FAILED` or stale `PROCESSING` events, flags mismatches as `RECONCILIATION_REQUIRED` with persisted `needsReconciliation=true`, records attempts, confirms `PENDING` orders on `SUCCESS`, and marks late/duplicate payments as `PAID_NEEDS_REFUND`.
- **Auth / Role:** Public (cryptographic webhook signature required).
- **Success (`200 OK`):** `{ "status": "PROCESSED" | "DUPLICATE_IGNORED" | "IGNORED", "eventId": "...", "eventType": "...", "gatewayOrderId": "..." }`.
- **Errors:** `401 Unauthorized` when signature/timestamp headers are invalid (or outside optional configured tolerance); `409 Conflict` if an identical active delivery is currently `PROCESSING`; `400 Bad Request` on malformed JSON or amount/currency mismatch (with `needsReconciliation=true` and `RECONCILIATION_REQUIRED` persisted for investigation).

---

### 4.6 Customer Notifications & Channel Preferences

For full request/response payloads, delivery audit states, and three-channel provider configuration, see [docs/NOTIFICATION_API_INTEGRATION.md](./docs/NOTIFICATION_API_INTEGRATION.md).

- `GET /api/notifications?unreadOnly=false&page=0&size=20` (`CUSTOMER`) → `200 OK` `PagedResponseDTO<NotificationResponseDTO>` ordered newest first (`createdAt DESC, id DESC`).
- `GET /api/notifications/unread-count` (`CUSTOMER`) → `200 OK` `{ "unreadCount": 3 }`.
- `PATCH /api/notifications/{id}/read` (`CUSTOMER`) → `200 OK` `NotificationResponseDTO` (`404` if missing or owned by another customer).
- `PATCH /api/notifications/read-all` (`CUSTOMER`) → `200 OK` `{ "updatedCount": 3, "unreadCount": 0 }`.
- `GET /api/notifications/preferences` (`CUSTOMER`) → `200 OK` `NotificationPreferenceResponseDTO` (`inAppEnabled=true`, `smsEnabled=false`, `whatsappEnabled=false` by default until opted in, plus `mobileAvailable`, `maskedMobile`, `systemChannels`, and `updatedAt`).
- `PUT /api/notifications/preferences` & `PATCH /api/notifications/preferences` (`CUSTOMER`) → `200 OK` `NotificationPreferenceResponseDTO` (`400` if no fields set or if enabling SMS/WhatsApp without a registered valid mobile number).

---

## 5. Admin Portal APIs

All `/api/admin/**` routes except `/api/admin/auth/login`, `/api/admin/auth/forgot-password`, `/api/admin/auth/verify-reset-token`, and `/api/admin/auth/reset-password` enforce `ROLE_ADMIN`. The admin logout endpoint requires an authenticated ADMIN token.

### 5.1 Admin Auth & Dashboard

- `POST /api/admin/auth/login` (Public, checks `ADMIN`) → `LoginRequestDTO` → `200` `LoginResponseDTO` (`403` for non-admins).
- `POST /api/admin/auth/logout` (Authenticated `ADMIN`; revokes current JWT) → `200` `{ loggedOut, timestamp }`.
- `GET /api/admin/auth/me` (`ADMIN`) → `200` `UserResponseDTO`.
- `POST /api/admin/auth/change-password` (`ADMIN`) → `ChangePasswordRequestDTO` → `200` `{ message, updatedAt }`.
- `POST /api/admin/auth/forgot-password` (Public, `ADMIN`-portal isolated; checks `ADMIN` role silently and returns uniform `200` `{ message, expiresInMinutes, cooldownSeconds }`, `429 RATE_LIMITED` within 60s).
- `POST /api/admin/auth/verify-reset-token` (Public, `ADMIN`-portal isolated) → `VerifyResetTokenRequestDTO` → `200` `{ valid: true, expiresAt, expiresInMinutes }` (`400 TOKEN_INVALID` including customer tokens, `409 TOKEN_USED`, `410 TOKEN_EXPIRED`).
- `POST /api/admin/auth/reset-password` (Public, `ADMIN`-portal isolated; increments `users.token_version` to revoke prior JWTs) → `ResetPasswordRequestDTO` → `200` `{ message, resetAt }`.
- `GET /api/admin/dashboard/overview` (`ADMIN`) → `200` `DashboardOverviewResponseDTO` (`totalRevenue`, `totalOrders`, `totalProducts`, `totalCustomers`, `pendingOrders`, `lowStockProducts`, `recentOrders[]`, `lowStockAlerts[]`).
- `GET /api/admin/dashboard/analytics?period=30d` & `GET /api/admin/reports/summary?period=30d` (`ADMIN`) → `period` in `7d | 30d | 90d | 1y` → `200` `AnalyticsReportResponseDTO` (`averageOrderValue`, `deliveredOrders`, `cancelledOrders`, `repeatCustomerRate`, `revenueSeries[]`, `categorySales[]`, `topSellingProducts[]`).

### 5.2 Markets, Categories, Subcategories & Suppliers

**Markets (`/api/admin/markets`):**

- `GET /api/admin/markets`, `GET /api/admin/markets/{id}` (`200` `MarketResponseDTO`).
- `POST /api/admin/markets` (`MarketRequestDTO` → `201`), `PUT /api/admin/markets/{id}` (`200`), `DELETE /api/admin/markets/{id}` (`204`, `409` if listings exist).

**Categories (`/api/admin/categories`):**

- `GET`, `GET /{id}`, `POST` (`CategoryRequestDTO` → `201`), `PUT /{id}` (`200`), `DELETE /{id}` (`204`, `409` if products exist), `GET /{categoryId}/subcategories`.

**Subcategories (`/api/admin/subcategories`):**

- `GET /{id}`, `POST` (`SubcategoryRequestDTO` → `201`), `PUT /{id}` (`200`), `DELETE /{id}` (`204`, `409` if products exist).

**Suppliers (`/api/admin/suppliers`):**

- `GET ?activeOnly=false`, `GET /{id}`, `POST` (`SupplierRequestDTO` → `201`), `PUT` (`200`), `DELETE` (`204`, `409` if listings exist).

### 5.3 Products, Vendor Listings, Inventory & Images

**Products (`/api/admin/products`):**

- `GET /api/admin/products?search=&categoryId=&active=&marketId=` → `200` `List<ProductResponseDTO>`.
- `GET /api/admin/products/{id}?marketId=` → `200` `ProductResponseDTO`.
- `POST /api/admin/products` (`ProductRequestDTO` — master fields plus optional initial/all-market listing fields) → `201` `ProductResponseDTO`.
- `PUT /api/admin/products/{id}` (`ProductRequestDTO`) → `200` `ProductResponseDTO`.
- `DELETE /api/admin/products/{id}` → `204` (`409` if historical order items reference the product).

**Vendor Listings (`/api/admin/listings`):**

- `GET /{id}`, `GET /product/{productId}`, `GET /market/{marketId}?availableOnly=false`.
- `POST /api/admin/listings` (`VendorListingRequestDTO` → `201`), `PUT /{id}` (`200`), `DELETE /{id}` (`204`, `409` if ordered).

**Inventory (`/api/admin/inventory`):**

- `GET /api/admin/inventory/low-stock` → `200` `List<VendorListingResponseDTO>`.
- `GET /api/admin/inventory/movements?vendorListingId=` → `200` `List<InventoryMovementResponseDTO>`.
- `PATCH /api/admin/inventory/{listingId}/adjust` & `POST /api/admin/inventory/adjust` (`InventoryAdjustmentRequestDTO`) → `200` `InventoryMovementResponseDTO`.

Example request:

```json
{
  "quantityChanged": 10,
  "movementType": "RESTOCK",
  "reason": "Morning wholesale mandi delivery"
}
```

**Images (`/api/admin/images`):**

- `POST /api/admin/images/upload` (`ImageUploadRequestDTO`: `{ "filename": "mango.png", "base64": "data:image/png;base64,..." }`) → `201` `{ "imageUrl": "/uploads/<uuid>.png" }`.
- `POST /api/admin/images/upload-file` (`multipart/form-data`, key `file`) → `201` `{ "imageUrl": "/uploads/<uuid>.jpg" }`.

### 5.4 Orders, Customers, Coupons, Delivery & Settings

**Orders (`/api/admin/orders`):**

- `GET /api/admin/orders?status=&marketId=&search=` → `200` `List<OrderResponseDTO>`.
- `GET /api/admin/orders/{id}` → `200` `OrderResponseDTO`.
- `PATCH /api/admin/orders/{id}/status` (`OrderStatusUpdateRequestDTO`: `{ "status": "PACKED", "description": "Packed at Bowenpally Hub" }`) → `200` `OrderResponseDTO`.

**Customers (`/api/admin/customers`):**

- `GET /api/admin/customers`, `GET /api/admin/customers/{id}` → `200` `CustomerSummaryResponseDTO`.
- `PATCH /api/admin/customers/{id}/status` (`CustomerStatusUpdateRequestDTO`: `{ "status": "BLOCKED" }`) → `200` `CustomerSummaryResponseDTO`.

**Coupons (`/api/admin/coupons`):**

- `GET`, `GET /{id}`, `POST` (`CouponRequestDTO` → `201`), `PUT /{id}` (`200`), `DELETE /{id}` (`204`, `409` if redeemed).

**Delivery Partners & Dispatch (`/api/admin/delivery`):**

- `GET /partners?status=`, `GET /partners/{id}`, `POST /partners` (`DeliveryPartnerRequestDTO` → `201`), `PUT /partners/{id}`, `DELETE /partners/{id}` (`204`).
- `GET /orders`, `GET /orders/{orderId}` → `200` `List<OrderDeliveryResponseDTO>` / `OrderDeliveryResponseDTO`.
- `PATCH /orders/{orderId}` (`DeliveryAssignmentRequestDTO`: `{ "deliveryPartnerId": 3, "status": "IN_TRANSIT", "deliveryNotes": "On the way" }`) → `200` `OrderDeliveryResponseDTO`.

**Store Settings (`/api/admin/settings`):**

- `GET /api/admin/settings` → `200` `StoreSettingsResponseDTO`.
- `PUT /api/admin/settings` (`StoreSettingsRequestDTO`) → `200` `StoreSettingsResponseDTO` (`sameDayCutoffHour` is optional: omitting it preserves the stored database value; providing `0..23` updates it).

**Admin Payments & Reconciliation Audit (`/api/admin/payments`):**

- `GET /api/admin/payments?status=&needsReconciliation=&orderId=` → `200` `List<PaymentResponseDTO>`.
- `GET /api/admin/payments/{paymentId}` → `200` `PaymentResponseDTO`.
- `GET /api/admin/payments/order/{orderId}` → `200` `List<PaymentResponseDTO>`.
- `GET /api/admin/payments/webhooks?gatewayOrderId=` → `200` `List<PaymentWebhookEventResponseDTO>`.
