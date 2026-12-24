# Blinkut Flash Sale — Architecture

This file describes the system that is implemented in this repo: services, request flow, data model, and the trade-offs behind those choices.

Design notes live in [`DESIGN.md`](DESIGN.md). Setup and API usage live in [`README.md`](README.md).

OpenAPI contracts: [`docs/openapi.yaml`](docs/openapi.yaml). Event payloads: [`docs/events.md`](docs/events.md).

Live public API: `https://8-231-122-220.nip.io`. Local public API: `http://localhost:8080`. On the live VM, Caddy serves HTTPS and forwards to Gateway `8080`. Ports `8081`–`8085` stay private.

## In one line

Gateway is the only public entry. Inventory owns stock. Checkout owns orders. Catalog owns the product read model. Payment mock owns fake payments. Redis carries tokens, rate limits, cache, and events.

## System diagram

```mermaid
flowchart LR
  Client[App / Postman / grader]

  subgraph edge [Public edge]
    GW[Gateway :8080]
  end

  subgraph write [Write side]
    INV[Inventory :8081]
    CHK[Checkout :8082]
    PAY[Payment mock :8085]
  end

  subgraph read [Read side]
    CAT[Catalog :8083]
  end

  subgraph async [Async]
    REDIS[(Redis cache + streams)]
    NOTE[Notification :8084]
  end

  MYSQL[(MySQL InnoDB)]

  Client --> GW
  GW --> INV
  GW --> CHK
  GW --> CAT
  CHK --> INV
  CHK --> PAY
  PAY -->|signed webhook| CHK
  INV --> MYSQL
  CHK --> MYSQL
  CAT --> MYSQL
  PAY --> MYSQL
  NOTE --> MYSQL
  INV -->|outbox| REDIS
  CHK -->|outbox| REDIS
  REDIS --> CAT
  REDIS --> NOTE
```

The client never calls Inventory, Checkout, or Catalog ports for the required public APIs. Checkout calls Inventory and Payment directly with `X-Internal-Key`. Payment mock sends the webhook to Checkout `:8082`. An outside caller can also send the webhook through Gateway `/api/payments/webhook`.

### Public request path

The client talks only to the Gateway. The Gateway reads the path and forwards the call.

```mermaid
flowchart TD
  U[User / Postman / test]
  G[Gateway :8080]
  I[Inventory :8081<br/>stock]
  C[Checkout :8082<br/>order]
  K[Catalog :8083<br/>products]

  U --> G
  G -->|setup, reserve| I
  G -->|checkout, order, webhook| C
  G -->|store products| K
```

### Buy flow

```mermaid
flowchart TD
  A[1. Setup<br/>stock + tokens]
  B[2. Reserve<br/>stock hold]
  C[3. Checkout<br/>order PENDING_PAYMENT]
  D[4. Payment mock]
  E{Payment result?}
  F[5a. CONFIRMED<br/>stock sold]
  G[5b. FAILED / CANCELLED<br/>stock wapas]
  H[6. Catalog stock update]

  A --> B --> C --> D --> E
  E -->|SUCCESS| F --> H
  E -->|FAIL or TIMEOUT| G --> H
```

### Async event path

Inventory and Checkout write the event to the MySQL outbox first, then publish it to Redis. Catalog applies stock events. Notification stores order events.

```mermaid
flowchart TD
  I[Inventory]
  C[Checkout]
  O[(MySQL outbox)]
  R[(Redis stream)]
  K[Catalog]
  N[Notification]

  I -->|stock event| O
  C -->|order event| O
  O --> R
  R -->|inventory.*| K
  R -->|order.*| N
```

## Service ownership

| Service | Owns | Does not own |
|---|---|---|
| Gateway | Public routing | Stock, orders, payments, catalog rows |
| Inventory | `available`, `reserved`, `confirmed_qty`, reservations | Orders, catalog cache |
| Checkout | Orders, idempotency, webhook processing, saga state | Stock counts |
| Payment mock | Payment rows and webhook dispatch | Order status |
| Catalog | `product_view` and product cache | Real stock writes |
| Notification | Notification rows | HTTP business API |

Catalog does not call Inventory over HTTP. If Inventory is slow, product reads still come from Catalog MySQL + Redis cache.

## Request flow

### Happy path

```mermaid
sequenceDiagram
  participant C as Client
  participant G as Gateway
  participant I as Inventory
  participant K as Checkout
  participant P as Payment
  participant R as Redis
  participant Cat as Catalog
  participant N as Notification

  C->>G: POST /api/eval/setup
  G->>I: seed stock + users
  I->>R: inventory.seeded
  R->>Cat: update product_view

  C->>G: POST /api/cart/reserve
  G->>I: atomic reserve
  I->>R: inventory.reserved
  I-->>C: reservation_id

  C->>G: POST /api/checkout + Idempotency-Key
  G->>K: start checkout
  K->>I: GET reservation
  K->>P: POST /internal/payments
  K-->>C: order PENDING_PAYMENT
  K->>R: order.pending
  R->>N: notification row

  P->>K: signed webhook SUCCEEDED
  K->>I: confirm reservation
  I->>R: inventory.confirmed
  K->>R: order.confirmed
  R->>Cat: stock snapshot
  R->>N: confirmed notification

  C->>G: GET /api/orders/{id}
  G-->>C: CONFIRMED
```

### Failure paths

| Case | What happens |
|---|---|
| Two users, last unit | InnoDB row lock. One reserve succeeds. The other gets `409` |
| Payment `FAILED` | Checkout releases reservation. Order `FAILED`. Stock returns to `available` |
| Payment `TIMEOUT` | Payment mock sends no webhook. Checkout cancels after timeout. Order `CANCELLED` |
| Reservation TTL | Inventory expires `RESERVED` rows. Later checkout gets `409` |
| Same `Idempotency-Key` | Checkout returns the first response. No second order |
| Duplicate webhook `event_id` | Checkout ignores the second webhook |

## Data model

One MySQL instance, separate databases.

### inventory

Stock invariant:

```text
seed_stock = available + reserved + confirmed_qty
```

| Table | Purpose |
|---|---|
| `inventory` | One row per store + product |
| `reservations` | Hold for one user, status `RESERVED` / `CONFIRMED` / `RELEASED` / `EXPIRED` |
| `outbox` | Stock events waiting to be published |

Reserve uses one atomic update:

```sql
UPDATE inventory
SET available = available - ?,
    reserved  = reserved  + ?,
    version   = version   + 1
WHERE store_id = ?
  AND product_id = ?
  AND available >= ?;
```

If that update changes 0 rows, the product is sold out.

### checkout

| Table | Purpose |
|---|---|
| `orders` | One order per reservation |
| `idempotency` | First checkout result for an `Idempotency-Key` |
| `processed_webhooks` | Stops a webhook from being applied twice |
| `outbox` | `order.*` events |

Order status:

```text
PENDING_PAYMENT -> CONFIRMED
PENDING_PAYMENT -> FAILED
PENDING_PAYMENT -> CANCELLED
```

### catalog

| Table | Purpose |
|---|---|
| `product_view` | Read model of product stock |
| `processed_events` | Catalog consumer idempotency |

### payment

| Table | Purpose |
|---|---|
| `payments` | One payment per order, outcome `SUCCESS` / `FAIL` / `TIMEOUT` |

### notification

| Table | Purpose |
|---|---|
| `notifications` | One row per consumed `order.*` event |

Full DDL: [`db/schema.sql`](db/schema.sql).

## Redis

| Key / stream | Used by | Job |
|---|---|---|
| `auth:token:{token}` | Inventory, Checkout, Catalog | Bearer token to user id |
| `ratelimit:reserve:{userId}:{second}` | Inventory | Per-user reserve limit |
| `inflight:{storeId}:{productId}` | Inventory | Waiting room in-flight cap |
| `wait:{storeId}:{productId}` | Inventory | Waiting room queue |
| `catalog:{storeId}` | Catalog | Product list cache, TTL 15s |
| `blinkut.events` | Inventory, Checkout, Catalog, Notification | Event stream |

MySQL is the source of truth for stock and orders. Redis is not the event store of record. Events are written to the MySQL outbox first, then published.

## Events

Full payload schemas: [`docs/events.md`](docs/events.md).

Envelope fields: `event_id`, `event_type`, `occurred_at`, `aggregate_id`, `sequence_no`, `payload`. Inventory reserve, confirm, and release events also copy `reservation_id` onto the envelope.

| Event | Publisher | Consumer |
|---|---|---|
| `inventory.seeded` | Inventory | Catalog |
| `inventory.reserved` | Inventory | Catalog |
| `inventory.confirmed` | Inventory | Catalog |
| `inventory.released` | Inventory | Catalog |
| `order.pending` | Checkout | Notification |
| `order.confirmed` | Checkout | Notification |
| `order.failed` | Checkout | Notification |
| `order.cancelled` | Checkout | Notification |

Catalog applies a stock snapshot only when `sequence_no` is newer. Duplicate `event_id`s are skipped.

## Auth

| Call | Check |
|---|---|
| Public client APIs except setup and webhook | `Authorization: Bearer <token>` |
| `POST /api/eval/setup` | Eval flag. No bearer token |
| `POST /api/payments/webhook` | `X-Signature` HMAC |
| Internal Inventory and Payment APIs | `X-Internal-Key` |

Gateway currently routes. Each service checks auth itself.

## Trade-offs

### MySQL row lock instead of Redis stock counter

Stock lives in InnoDB. The reserve `UPDATE ... WHERE available >= qty` takes a row lock, so two concurrent reserves cannot both take the last unit. Redis would be faster, but a Redis-only counter can drift from the order database. The trade-off is lower write throughput on a hot product row. Extra traffic is shed with `429`.

### Separate databases per service

Each service has its own schema. That keeps ownership clear and matches the microservice split. The cost is no cross-database join or transaction. Checkout cannot lock Inventory stock itself; it must call Inventory APIs and then react to the result.

### Outbox + Redis Streams instead of dual write

Inventory and Checkout write the business row and the outbox row in MySQL, then a publisher sends the event to Redis. If publish fails, the event stays pending and can be retried. The cost is a short delay before Catalog and Notification catch up. Catalog cache TTL is 15 seconds, and an Inventory event deletes the cache key.

### Catalog read model instead of live Inventory reads

Store pages are read-heavy. Catalog serves `product_view` and Redis cache, so product reads do not stampede Inventory. The cost is brief lag after reserve/confirm/release. Replay can rebuild the view from `blinkut.events`.

### Payment mock instead of a real gateway

Tests need a controllable SUCCESS / FAIL / TIMEOUT result. The mock signs webhooks with the same HMAC Checkout verifies. The cost is that this is not a real payment provider.

### Gateway routes, services authenticate

Keeping auth in each service means a direct call to `8081`/`8082`/`8083` still checks the token. The cost is duplicated filter code, and Gateway does not yet add correlation ids or rate limits.

### Schema from `db/schema.sql`, not startup migration

Tables are created once from `db/schema.sql`. Services use `ddl-auto=none` and do not mutate schema on boot. The cost is a manual setup step before first run.

## What is implemented vs later work

Implemented:

- Required public APIs on Gateway
- OpenAPI and event schemas
- Atomic reserve, confirm, release, TTL
- Checkout saga, idempotency, signed webhook, timeout cancel
- Catalog consumer, cache, replay
- Notification consumer
- Per-user reserve rate limit
- Waiting room
- Docker Compose
- Public deploy at `https://8-231-122-220.nip.io`
- k6 load report, live oversell `0`

Later:

- Chaos and DLQ
- Prometheus / Grafana
- Ops copilot

## Ports

| Service | Port |
|---|---|
| Gateway | 8080 |
| Inventory | 8081 |
| Checkout | 8082 |
| Catalog | 8083 |
| Notification | 8084 |
| Payment mock | 8085 |
