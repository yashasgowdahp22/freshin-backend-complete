# Fresh.in Standalone Backend — Test & Verification Report

**Project:** Fresh.in Standalone Backend (`fresh-backend`)  
**Stack:** Java 21, Spring Boot `4.0.10`, Hibernate ORM / Spring Data JPA, Flyway (`V1`–`V10`), MySQL 8.0.46 / H2 (MySQL Mode)

---

## 1. Executive Summary

The standalone backend delivery package builds cleanly and passes all **183 automated tests across 30 test classes** with **0 failures, 0 errors, and 0 skipped tests**. In addition, real **MySQL 8.0.46 (`InnoDB`, `REPEATABLE-READ`)** verification passed across Flyway migrations (`V1`–`V10`), Hibernate `ddl-auto=validate`, multi-instance concurrency hardening (payment initiation and webhook claiming after gap-lock fixes), COD regression without gateway credentials, and UTC cross-timezone persistence (`Asia/Kolkata` and `America/New_York`).

---

## 2. Automated Maven Test Suite (H2 In-Memory MySQL Mode)

Executed directly inside the standalone delivery folder (`.\mvnw.cmd test` using `application-test.properties` / `application-flyway-test.properties`):

| Scope | Test Classes | Tests Passed | Failures | Errors | Skipped | Status |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| Full Backend Suite | **30** | **183** | 0 | 0 | 0 | **PASS** |
| Focused Payment & Gateway Subset | **3** | **37** | 0 | 0 | 0 | **PASS** |

Focused payment test breakdown:
- `CashfreePaymentGatewayClientTest` — **8 tests** (Cashfree request/response serialization, error/timeout classification, HMAC webhook verification, URL/sandbox validation)
- `CashfreePaymentIntegrationTest` — **26 tests** (initiation session reuse, retry recovery, verification, amount/currency mismatch fail-closed + `502`/`400` mapping, webhook HMAC, duplicate & stale claim recovery, cancelled-order late capture `PAID_NEEDS_REFUND`, reservation fencing)
- `PaymentAndDeliveryServiceTest` — **3 tests** (`COD_PENDING` flow, delivery settlement to `PAID`, customer/admin delivery workflow)

---

## 3. MySQL 8.0.46 Multi-Instance & Schema Verification

Executed prior to packaging against an isolated disposable MySQL `8.0.46` instance (`127.0.0.1:33313/freshin_p2_test`, engine `InnoDB`, isolation `REPEATABLE-READ`), keeping normal development database `localhost:3306/freshin_backend` completely untouched:

| Verification Area | Setup & Isolation | Observed Result |
| --- | --- | --- |
| **Flyway `V1`–`V10` + `ddl-auto=validate` + Startup** | Real MySQL `8.0.46` InnoDB | All `10/10` migrations succeeded (`flyway_schema_history=10`), Hibernate validation passed, application context started cleanly |
| **L3 P2 Subcategory & Category Concurrency** | Real MySQL `8.0.46` (`REPEATABLE-READ`), 9 focused tests | `9/9` passed, zero deadlocks, zero lock timeouts |
| **Two-Instance Payment Initiation Concurrency** | 2 independent backend JVM instances sharing MySQL `8.0.46` + local mock Cashfree HTTP stub | `10/10` concurrency rounds passed (`40/40` HTTP `201` across concurrent orders), same-order reservation & fencing preserved, **0 deadlocks**, **0 lock timeouts**, zero duplicate Cashfree orders |
| **Two-Instance Webhook Concurrency & Fencing** | 2 independent backend JVM instances sharing MySQL `8.0.46` | `10/10` concurrency rounds passed (`200 OK` / `DUPLICATE_IGNORED`), distinct concurrent events handled without `gap-lock` deadlocks, stale `PROCESSING` claim recovery + monotonic timestamp fencing preserved, **0 deadlocks**, **0 lock timeouts** |
| **COD Regression Without Cashfree Credentials** | Running without `PAYMENT_GATEWAY_*` keys | Online `UPI`/`CARD` returned `503 Service Unavailable`; `COD` order placement, `COD_PENDING` initiation, and `DELIVERED` -> `PAID` settlement succeeded end-to-end |
| **UTC Cross-Timezone Persistence (`UtcTimestampJdbcType`)** | Real MySQL `8.0.46` `DATETIME(6)` across `Asia/Kolkata` and `America/New_York` JVMs | Identical UTC instants and microsecond precision preserved across `Payment`, `PaymentAttempt`, and `PaymentWebhookEvent` |

All disposable MySQL test records were cleanly verified removed (`users=0`, `products=0`, `orders=0`, `payments=0`, `payment_attempts=0`, `payment_webhook_events=0`; `flyway_schema_history=10`).

---

## 4. Packaging & Artifact Integrity Checks

- **V1–V10 Migration Integrity:** All 10 SQL migration files match byte-for-byte with the source backend workspace.
- **Postman Collection & Environment:** Valid Postman Collection v2.1.0 (`24` requests in `6` folders) and Postman Environment (`13` variables), JSON-validated and copied unchanged.
- **Credential Hygiene:** No `.env`, `.git/`, `target/`, `uploads/`, real secrets, real tokens, or DB passwords included; `.env.example` contains placeholders only.

---

## 5. Known Limitations & Pending External Dependencies

1. **Live Cashfree Sandbox API & Hosted Checkout Execution:** Real calls to `https://sandbox.cashfree.com/pg` and browser/SDK checkout rendering require company Cashfree Sandbox keys and frontend Hosted Checkout integration (owned by Mahesh).
2. **Production Payment Mode Blocked Intentionally:** This delivery enforces `SANDBOX`-only configuration for online payments; switching to production requires company approval and deployment configuration review.
3. **Live SMS & WhatsApp Providers:** Real SMS dispatch (DLT + HTTP gateway account) and Meta WhatsApp Cloud API (WABA + approved message templates) are unconfigured; local verification used mock and loopback HTTP adapters. Delivery-receipt webhooks for `ACCEPTED` -> handset `DELIVERED` updates are not part of this scope.
4. **Simultaneous Cold-Start Admin Seed Caveat:** Bootstrapping two JVM instances at the exact same instant against an empty `users` table with identical `SEED_ADMIN_EMAIL` could race on the initial admin insert; starting sequentially or after initial seeding avoids this cleanly.
