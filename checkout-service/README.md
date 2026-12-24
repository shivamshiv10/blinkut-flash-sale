# Checkout Service

This file is for anyone new to the project. It explains what Checkout does, why it exists, and how a reservation becomes an order after payment.

## In one line

**Checkout turns a reservation into an order.** It runs on port `8082`. Inventory holds the stock. Checkout creates the order, starts payment, and after the payment result asks Inventory to confirm or release that hold.

## Why it exists

A reserve only holds stock. The sale is not finished until payment succeeds.

- Checkout checks that the reservation is still `RESERVED` and belongs to this user.
- The same checkout request must not create two orders. `Idempotency-Key` stops that.
- Payment success confirms the sale. Payment failure or timeout puts the stock back.
- Other services learn the order result from Redis events, not by calling Checkout.

Order status must be one of:

```text
PENDING_PAYMENT -> CONFIRMED
PENDING_PAYMENT -> FAILED
PENDING_PAYMENT -> CANCELLED
```

## Diagram — checkout flow

![Checkout Flow Blinkut](docs/checkout-flow.png)

The client calls the Gateway. The Gateway forwards checkout, get-order, and the payment webhook to Checkout. Checkout reads the reservation from Inventory, creates a payment on the Payment mock, then waits for the webhook. After the result, Checkout writes an `order.*` event to the outbox.

One detail the diagram shortens: Checkout writes `order.pending` as soon as the order is created, not only after confirm or fail.

## What Checkout stores

Checkout uses the MySQL database `checkout`. These tables must already exist. The service does not create them on startup. The schema is in `db/schema.sql`.

| Table | Job |
|---|---|
| `orders` | One order for one reservation |
| `idempotency` | Stores the first checkout result for an `Idempotency-Key` |
| `processed_webhooks` | Stops the same payment webhook from being applied twice |
| `outbox` | Order events waiting to be published |

Order columns that matter while testing:

| Column | Meaning |
|---|---|
| `id` | Order id returned to the client |
| `reservation_id` | Hold created by Inventory |
| `status` | `PENDING_PAYMENT`, `CONFIRMED`, `FAILED`, or `CANCELLED` |
| `payment_id` | Id returned by the Payment mock |
| `idempotency_key` | Client key for this checkout |

## APIs

Public APIs go through the Gateway. Live: `https://8-231-122-220.nip.io`. Local: `http://localhost:8080`.

| API | Who calls it | What it does |
|---|---|---|
| `POST /api/checkout` | App | Creates an order from a reservation |
| `GET /api/orders/{id}` | App | Reads one order |
| `POST /api/payments/webhook` | Payment mock | Sends payment success or failure |

Checkout and get-order need a Bearer token. The webhook does not use a token. It uses `X-Signature`.

Checkout also calls other services directly. Those calls stay off the Gateway.

| Call | Who receives it | What it does |
|---|---|---|
| `GET /internal/reservations/{id}` | Inventory `:8081` | Checks the hold is still active |
| `POST /internal/reservations/{id}/confirm` | Inventory `:8081` | Completes the sale |
| `POST /internal/reservations/{id}/release` | Inventory `:8081` | Puts reserved stock back |
| `POST /internal/payments` | Payment mock `:8085` | Starts payment |

Internal calls need the header `X-Internal-Key`.

## Step 1 — checkout

The user already reserved stock and has a `reservation_id`:

```http
POST https://8-231-122-220.nip.io/api/checkout
Authorization: Bearer <token>
Idempotency-Key: checkout-1
Content-Type: application/json

{
  "reservation_id": "..."
}
```

Checkout does this in order:

1. Checks the bearer token in Redis. A missing or bad token returns `401`.
2. Requires `Idempotency-Key`. A missing key returns `400`.
3. If this key was already used with the same reservation, Checkout returns the stored response.
4. Reads the reservation from Inventory.
5. If the reservation is missing, expired, released, or belongs to another user, Checkout returns `409 RESERVATION_INVALID`.
6. Creates an order with status `PENDING_PAYMENT` and writes `order.pending`.
7. Calls Payment mock to start payment.
8. Returns the order id and `PENDING_PAYMENT`.

Optional eval header:

```http
X-Payment-Outcome: SUCCESS
```

Allowed values are `SUCCESS`, `FAIL`, and `TIMEOUT`. If the header is missing, Checkout sends `SUCCESS`.

## Step 2 — payment webhook

The Payment mock waits a short delay, then calls Checkout:

```http
POST http://localhost:8082/api/payments/webhook
X-Signature: t=<unix>,v1=<hmac>
Content-Type: application/json

{
  "event_id": "...",
  "payment_id": "...",
  "order_id": "...",
  "reservation_id": "...",
  "status": "SUCCEEDED"
}
```

An outside caller can also send the webhook through the Gateway:

```text
POST https://8-231-122-220.nip.io/api/payments/webhook
```

Checkout then:

1. Verifies `X-Signature` with the webhook secret. A bad or old signature returns `401`.
2. Ignores a webhook whose `event_id` was already processed.
3. On `SUCCEEDED`, asks Inventory to confirm, sets the order to `CONFIRMED`, and writes `order.confirmed`.
4. On `FAILED`, asks Inventory to release, sets the order to `FAILED`, and writes `order.failed`.

If Inventory confirm returns `409` because the reservation is no longer active, Checkout leaves the order unchanged. A late webhook cannot confirm an order that timeout already cancelled.

## Step 3 — read the order

```http
GET https://8-231-122-220.nip.io/api/orders/{id}
Authorization: Bearer <token>
```

The response includes `id`, `status`, `reservation_id`, `store_id`, `product_id`, and `qty`. A missing order returns `404`.

Right after checkout the status is usually `PENDING_PAYMENT`. After a successful webhook it becomes `CONFIRMED`.

## Step 4 — payment timeout

If payment never sends a webhook, the order must not stay `PENDING_PAYMENT` forever. `PaymentTimeoutJob` runs every 1 second. If an order is still pending after `blinkut.payment-timeout-seconds` (local default 8), Checkout:

- marks the order `CANCELLED`
- asks Inventory to release with reason `PAYMENT_TIMEOUT`
- writes `order.cancelled`

## Step 5 — outbox and Redis

Every order status change is written to the `outbox` table. `OutboxPublisher` runs every 500 ms, sends pending events to the Redis stream `blinkut.events`, and marks them `PUBLISHED`.

Notification reads these events and stores a notification row. Checkout does not call Notification.

Event names:

| Event | When |
|---|---|
| `order.pending` | Checkout creates the order |
| `order.confirmed` | Payment success |
| `order.failed` | Payment fail |
| `order.cancelled` | Payment timeout |

## What Checkout does, and what other services do

| Job | Who does it |
|---|---|
| Hold, confirm, release stock | Inventory |
| Create the order and apply the webhook | Checkout |
| Fake the payment and send the webhook | Payment mock |
| Forward `/api/checkout`, `/api/orders/**`, `/api/payments/webhook` | Gateway |
| Store the customer notification | Notification |

## application.properties

`src/main/resources/application.properties` holds Checkout settings. Spring reads this file when the service starts.

A second file, `application-local.properties`, loads only when the `local` profile is active. That file holds the local MySQL password.

### Profile `local`

| File | When it loads |
|---|---|
| `application.properties` | Always |
| `application-local.properties` | Only when profile is `local` |

Start Checkout with the local profile:

```text
--spring.profiles.active=local
```

### Port and name

```properties
server.port=8082
spring.application.name=checkout-service
```

### MySQL

```properties
spring.datasource.url=jdbc:mysql://localhost:3306/checkout?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC
spring.datasource.username=${MYSQL_USER:root}
spring.datasource.password=${MYSQL_PASSWORD:}
```

Checkout connects to the MySQL database `checkout`.

### Redis

```properties
spring.data.redis.host=localhost
spring.data.redis.port=6379
```

Checkout uses Redis to:

- check user tokens
- publish outbox events to `blinkut.events`

### JPA

```properties
spring.jpa.hibernate.ddl-auto=none
spring.jpa.open-in-view=false
spring.jpa.properties.hibernate.jdbc.time_zone=Asia/Kolkata
```

- `ddl-auto=none` — Hibernate does not create or change tables. Tables must already exist.
- `open-in-view=false` — the database connection is not kept open after the request finishes.
- `hibernate.jdbc.time_zone=Asia/Kolkata` — timeout checks use India time.

### Blinkut settings

```properties
blinkut.eval-enabled=${EVAL_ENDPOINTS_ENABLED:true}
blinkut.internal-api-key=${INTERNAL_API_KEY:dev-internal-key}
blinkut.webhook-secret=${WEBHOOK_SECRET:whsec_aiopen_r2_test}
blinkut.webhook-tolerance-seconds=${WEBHOOK_TOLERANCE_SECONDS:300}
blinkut.payment-timeout-seconds=${PAYMENT_TIMEOUT_SECONDS:8}
blinkut.inventory-base-url=${INVENTORY_BASE_URL:http://localhost:8081}
blinkut.payment-base-url=${PAYMENT_BASE_URL:http://localhost:8085}
```

| Setting | Default | Job |
|---|---|---|
| `blinkut.eval-enabled` | `true` | Allows `X-Payment-Outcome` to choose SUCCESS, FAIL, or TIMEOUT |
| `blinkut.internal-api-key` | `dev-internal-key` | Key for Inventory and Payment internal calls |
| `blinkut.webhook-secret` | `whsec_aiopen_r2_test` | Secret used to verify webhook signatures |
| `blinkut.webhook-tolerance-seconds` | `300` | Rejects a webhook whose timestamp is too old |
| `blinkut.payment-timeout-seconds` | `8` | Cancels an unpaid order after 8 seconds |
| `blinkut.inventory-base-url` | `http://localhost:8081` | Inventory address |
| `blinkut.payment-base-url` | `http://localhost:8085` | Payment mock address |

Checkout, Inventory, and Payment must use the same internal key. Checkout and Payment must use the same webhook secret.

### Health

```properties
management.endpoints.web.exposure.include=health
```

```text
http://localhost:8082/actuator/health
```

## Code map

```text
checkout-service/
  src/main/java/com/blinkut/checkout/
    CheckoutApplication.java
    controller/CheckoutController.java
    controller/WebhookController.java
    config/AuthFilter.java
    config/SignatureUtil.java
    client/InventoryClient.java
    client/PaymentClient.java
    service/impl/CheckoutServiceImpl.java
    scheduler/OutboxPublisher.java
    scheduler/PaymentTimeoutJob.java
  src/main/resources/application.properties
  src/main/resources/application-local.properties
  docs/checkout-flow.png
```

| File | What to read it for |
|---|---|
| `CheckoutController` | Checkout and get-order APIs |
| `WebhookController` | Payment webhook API |
| `AuthFilter` | Bearer token check |
| `CheckoutServiceImpl` | Order create, webhook, timeout, outbox |
| `InventoryClient` | Confirm, release, reservation read |
| `PaymentClient` | Start payment |
| `SignatureUtil` | Webhook HMAC check |
| `OutboxPublisher` | Redis event publish |
| `PaymentTimeoutJob` | Cancel unpaid orders |
| `application.properties` | Port, MySQL, Redis, Blinkut settings |

## How to run it

MySQL and Redis must already be running. Inventory and Payment mock must also be running, because Checkout calls both. The `checkout` database tables must already exist. Then:

```powershell
cd C:\Code\blinkut-flash-sale\checkout-service
mvn spring-boot:run "-Dspring-boot.run.profiles=local"
```

Checkout is ready when it is listening on port `8082`. Public calls still go to the Gateway. Local: `http://localhost:8080`. Live: `https://8-231-122-220.nip.io`. Direct Checkout port `8082` is not public on the live VM.
