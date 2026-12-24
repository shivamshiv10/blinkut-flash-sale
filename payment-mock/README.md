# Payment Mock

This file is for anyone new to the project. It explains what Payment mock does, why it exists, and how a payment result reaches Checkout.

## In one line

**Payment mock is a fake payment provider.** It runs on port `8085`. Checkout asks it to start a payment. After a short delay, Payment mock sends a signed webhook back to Checkout. It does not talk to a real bank.

## Why it exists

Checkout needs a payment result before it can confirm or release stock. A real payment gateway is slow and hard to control in tests. Payment mock makes that result predictable.

- Checkout can ask for `SUCCESS`, `FAIL`, or `TIMEOUT`.
- Success and fail send a webhook. Timeout sends nothing, so Checkout can test its own timeout job.
- The webhook is signed, so Checkout can reject a fake caller.
- The same order cannot create two payments.

Payment mock is not on the Gateway. Checkout calls it directly.

## Diagram — payment flow

![Payment Flow Blinkut](docs/payment-flow.png)

Checkout creates an order, then calls `POST /internal/payments`. Payment mock stores a `PENDING` row and returns `payment_id`. `WebhookDispatcher` later sends `SUCCEEDED` or `FAILED` to Checkout, or marks the payment `TIMED_OUT` and sends no webhook.

## What Payment mock stores

Payment mock uses the MySQL database `payment`. This table must already exist. The service does not create it on startup. The schema is in `db/schema.sql`.

| Table | Job |
|---|---|
| `payments` | One payment for one order |

Payment columns:

| Column | Meaning |
|---|---|
| `id` | Payment id returned to Checkout |
| `order_id` | Checkout order |
| `reservation_id` | Inventory hold |
| `outcome` | `SUCCESS`, `FAIL`, or `TIMEOUT` |
| `status` | `PENDING`, `WEBHOOK_SENT`, or `TIMED_OUT` |
| `webhook_due_at` | When the webhook may be sent |
| `webhook_sent_at` | When the webhook was delivered |

Payment mock does not use Redis.

## APIs

There is no public Payment API on the Gateway. On the live VM port `8085` is not public. Public payment results show up through Checkout on `https://8-231-122-220.nip.io`.

| API | Who calls it | What it does |
|---|---|---|
| `POST /internal/payments` | Checkout | Starts a payment and returns `payment_id` |

This call needs the header `X-Internal-Key`. A missing or wrong key returns `401`.

Payment mock then calls Checkout:

| API | Who receives it | What it does |
|---|---|---|
| `POST /api/payments/webhook` | Checkout `:8082` | Sends `SUCCEEDED` or `FAILED` |

The local webhook URL is `http://localhost:8082/api/payments/webhook`. On Docker Compose the webhook URL is the Checkout service name inside the VM. Payment mock does not send the webhook through the Gateway. An outside caller can still post a signed webhook to the live Gateway: `https://8-231-122-220.nip.io/api/payments/webhook`.

## Step 1 — create payment

Checkout sends:

```http
POST http://localhost:8085/internal/payments
X-Internal-Key: dev-internal-key
Content-Type: application/json

{
  "order_id": "...",
  "reservation_id": "...",
  "outcome": "SUCCESS",
  "correlation_id": ""
}
```

Payment mock then:

1. Checks `X-Internal-Key`.
2. If this `order_id` already has a payment, returns the existing `payment_id`.
3. Otherwise inserts a `PENDING` row.
4. Sets `webhook_due_at` to now plus `blinkut.delay-ms` (default 400 ms).
5. Returns `{ "payment_id": "...", "status": "PENDING" }`.

If `outcome` is missing, Payment mock uses `blinkut.fail-rate`. Local default fail rate is `0`, so the payment succeeds.

A direct test call with no JSON body returns `400`. The body must include `order_id` and `reservation_id`.

## Step 2 — send the webhook

`WebhookDispatcher` runs every 200 ms. For each `PENDING` payment whose `webhook_due_at` has passed:

**SUCCESS**

- webhook `status` = `SUCCEEDED`
- payment `status` becomes `WEBHOOK_SENT`

**FAIL**

- webhook `status` = `FAILED`
- payment `status` becomes `WEBHOOK_SENT`

**TIMEOUT**

- no webhook is sent
- payment `status` becomes `TIMED_OUT`
- Checkout later cancels the unpaid order

Webhook body:

```json
{
  "event_id": "...",
  "payment_id": "...",
  "order_id": "...",
  "reservation_id": "...",
  "status": "SUCCEEDED"
}
```

Header:

```http
X-Signature: t=<unix>,v1=<hmac>
```

The HMAC is `HmacSHA256` of `{timestamp}.{rawBody}` using the webhook secret. If Checkout is down, the payment stays `PENDING` and the next tick retries.

## Step 3 — what Checkout does next

| Webhook | Checkout | Inventory |
|---|---|---|
| `SUCCEEDED` | Order `CONFIRMED` | Confirm reservation |
| `FAILED` | Order `FAILED` | Release reservation |
| No webhook, timeout | Order `CANCELLED` | Release reservation |

## What Payment mock does, and what other services do

| Job | Who does it |
|---|---|
| Start payment during checkout | Checkout |
| Store the payment and choose the result | Payment mock |
| Verify the webhook and update the order | Checkout |
| Confirm or release stock | Inventory |

## application.properties

`src/main/resources/application.properties` holds Payment mock settings. Spring reads this file when the service starts.

A second file, `application-local.properties`, loads only when the `local` profile is active. That file holds the local MySQL password.

### Profile `local`

| File | When it loads |
|---|---|
| `application.properties` | Always |
| `application-local.properties` | Only when profile is `local` |

Start Payment mock with the local profile:

```text
--spring.profiles.active=local
```

### Port and name

```properties
server.port=8085
spring.application.name=payment-mock
```

### MySQL

```properties
spring.datasource.url=jdbc:mysql://localhost:3306/payment?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC
spring.datasource.username=${MYSQL_USER:root}
spring.datasource.password=${MYSQL_PASSWORD:}
```

Payment mock connects to the MySQL database `payment`.

### JPA

```properties
spring.jpa.hibernate.ddl-auto=none
spring.jpa.open-in-view=false
spring.jpa.properties.hibernate.jdbc.time_zone=Asia/Kolkata
```

- `ddl-auto=none` — Hibernate does not create or change tables. The `payments` table must already exist.

### Blinkut settings

```properties
blinkut.internal-api-key=${INTERNAL_API_KEY:dev-internal-key}
blinkut.webhook-secret=${WEBHOOK_SECRET:whsec_aiopen_r2_test}
blinkut.webhook-url=${CHECKOUT_WEBHOOK_URL:http://localhost:8082/api/payments/webhook}
blinkut.delay-ms=${PAYMENT_DELAY_MS:400}
blinkut.fail-rate=${PAYMENT_FAIL_RATE:0}
```

| Setting | Default | Job |
|---|---|---|
| `blinkut.internal-api-key` | `dev-internal-key` | Key Checkout must send |
| `blinkut.webhook-secret` | `whsec_aiopen_r2_test` | Secret used to sign the webhook |
| `blinkut.webhook-url` | `http://localhost:8082/api/payments/webhook` | Checkout webhook address |
| `blinkut.delay-ms` | `400` | Wait before sending the webhook |
| `blinkut.fail-rate` | `0` | Chance of FAIL when outcome is omitted |

Checkout and Payment mock must use the same internal key and the same webhook secret.

### Health

```properties
management.endpoints.web.exposure.include=health
```

```text
http://localhost:8085/actuator/health
```

## Code map

```text
payment-mock/
  src/main/java/com/blinkut/payment/
    PaymentApplication.java
    controller/PaymentController.java
    config/InternalAuthFilter.java
    config/SignatureUtil.java
    service/impl/PaymentServiceImpl.java
    scheduler/WebhookDispatcher.java
  src/main/resources/application.properties
  src/main/resources/application-local.properties
  docs/payment-flow.png
```

| File | What to read it for |
|---|---|
| `PaymentController` | Create payment API |
| `InternalAuthFilter` | `X-Internal-Key` check |
| `PaymentServiceImpl` | Insert payment and send webhook |
| `WebhookDispatcher` | Poll due payments |
| `SignatureUtil` | Webhook HMAC sign |
| `application.properties` | Port, MySQL, delay, webhook URL |

## How to run it

MySQL must already be running. Checkout should also be running if you want the webhook to succeed. The `payment` database table must already exist. Then:

```powershell
cd C:\Code\blinkut-flash-sale\payment-mock
mvn spring-boot:run "-Dspring-boot.run.profiles=local"
```

Payment mock is ready when it is listening on port `8085`. Do not call it through the Gateway.
