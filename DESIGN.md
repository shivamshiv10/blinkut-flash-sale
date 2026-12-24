# Blinkut Flash Sale — Design

Festival night, 8 PM. Blinkut drops 50,000 units of 20 hot products across 500 dark stores. Last year three things broke:

- **9% oversell** — more orders were confirmed than stock existed, then cancelled.
- **Checkout collapsed at ~3,000 requests/sec.**
- **App stock lagged the shelves by minutes.**

This design must ensure that during the spike **not a single extra unit is sold**, checkout stays idempotent, and catalog stock is correct within seconds.

Running system: [`ARCHITECTURE.md`](ARCHITECTURE.md). Setup and APIs: [`README.md`](README.md). Contracts: [`docs/openapi.yaml`](docs/openapi.yaml), [`docs/events.md`](docs/events.md), [`db/schema.sql`](db/schema.sql).

Live public API: `https://8-231-122-220.nip.io`  
Local public API: `http://localhost:8080`

---

## 1. When is it done

| Check | Expected |
|---|---|
| 100 people, 10 units, one store + one product | Exactly 10 confirmed. The rest `409`. Oversell = 0 |
| Payment success | Order `CONFIRMED`, reserved stock permanently reduced |
| Payment fail or webhook timeout | Reservation released, stock restored, order `FAILED` / `CANCELLED` |
| Same `Idempotency-Key` | Same order, no second charge |
| Catalog | New stock within seconds after reserve/confirm/release |
| Inventory slow / down | Catalog still returns `200` (cache + read model) |
| Extra spike | `429` + `Retry-After` |
| Load report | RPS, p95, error rate, oversell count **0** |

---

## 2. Stack

| Piece | Choice | Job |
|---|---|---|
| Language | Java 17 | Separate Spring Boot services |
| API | Spring Boot 3.3.x | One service, one job |
| DB access | Spring Data JPA | Entities plus atomic stock SQL |
| Schema | `db/schema.sql` | Tables exist before services start. `ddl-auto=none` |
| Database | MySQL 8, InnoDB | Stock, orders, outbox. Row locks come from here |
| Cache, rate limit, waiting room, tokens | Redis | Protects Catalog and Inventory under spike |
| Event backbone | Redis Streams | Outbox publisher writes `blinkut.events` |
| Service-to-service | REST + `X-Internal-Key` | Checkout calls Inventory and Payment |
| Public entry | Spring Cloud Gateway, port **8080** | All required URLs on one host |
| API doc | `docs/openapi.yaml` | Public contracts |
| Load | k6 | `loadtest/flash.js` |

**MySQL:** stock, reservations, orders, idempotency, outbox.  
**Redis:** catalog cache, rate limit, waiting room, bearer tokens, event stream.  
**MySQL is not the event bus.** The outbox is written in MySQL. The publisher puts it on the Redis Stream.

One MySQL instance, separate databases: `inventory`, `checkout`, `catalog`, `notification`, `payment`.

---

## 3. HLD

```mermaid
flowchart LR
  Client[App / k6 / grader]

  subgraph edge [Edge]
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
    REDIS[(Redis Streams + cache)]
    NOTE[Notification worker]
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
  INV -->|outbox publisher| REDIS
  CHK -->|outbox publisher| REDIS
  REDIS --> CAT
  REDIS --> NOTE
```

### Service ownership

| Service | Source of truth | Public API |
|---|---|---|
| **Gateway** | Nothing. Routes only | All required `/api/**` |
| **Inventory** | `available`, `reserved`, `confirmed_qty`, reservations | `POST /api/cart/reserve`, `POST /api/eval/setup` |
| **Checkout** | Orders, idempotency, saga state | `POST /api/checkout`, `GET /api/orders/:id`, `POST /api/payments/webhook` |
| **Payment mock** | Payment rows | Internal create. Sends the webhook to Checkout |
| **Catalog** | Read model. Does not call Inventory over HTTP | `GET /api/stores/:storeId/products` |
| **Notification** | Notification log | No public URL |

Catalog and Inventory communicate only through events. If Inventory is slow, the product list still stays up.

### Auth

- `POST /api/eval/setup` is open only when eval is enabled. Otherwise `404`.
- Setup creates users and writes `auth:token:{token} -> {userId}` in Redis.
- Other client APIs: `Authorization: Bearer <token>`.
- The payment webhook uses `X-Signature`, not a bearer token.
- Services send `X-Internal-Key` to each other.
- Gateway routes. Each service checks auth itself.

---

## 4. Flow of one purchase

### 4.1 Happy path

```mermaid
sequenceDiagram
  participant C as Client
  participant G as Gateway
  participant I as Inventory
  participant K as Checkout
  participant P as Payment
  participant R as Redis Stream
  participant Cat as Catalog

  C->>G: POST /api/eval/setup
  G->>I: seed stock + users
  I->>R: inventory.seeded
  R->>Cat: read model update

  C->>G: POST /api/cart/reserve
  G->>I: atomic reserve
  I->>R: inventory.reserved
  I-->>C: reservation_id

  C->>G: POST /api/checkout + Idempotency-Key
  G->>K: start saga
  K->>I: is reservation still RESERVED?
  K->>P: create payment
  K-->>C: order id, status PENDING_PAYMENT

  P->>K: POST /api/payments/webhook (signed, delayed)
  K->>I: confirm
  I->>R: inventory.confirmed
  K->>R: order.confirmed
  R->>Cat: available snapshot

  C->>G: GET /api/orders/:id
  G-->>C: CONFIRMED
```

An outside caller can also send the webhook through Gateway `/api/payments/webhook`.

### 4.2 Two people, last unit

Both send `POST /api/cart/reserve` at the same time. MySQL InnoDB locks that **one row**. The first transaction updates when `available >= qty`. The second gets `0 rows` and returns `409 SOLD_OUT`. Stock does not go negative.

### 4.3 Payment fail

The webhook arrives as `FAILED`. Checkout asks Inventory to release: `reserved` goes down, `available` comes back. Order `FAILED`. Events `order.failed` + `inventory.released`. Notification stores the failed result.

### 4.4 Webhook timeout

On `TIMEOUT`, the payment mock does **not** send a webhook. Checkout's scheduler looks at `PENDING_PAYMENT` orders. After the payment timeout it compensates: release + order `CANCELLED`.

If the webhook arrives late, the reservation is no longer `RESERVED`. Confirm returns `409`. The order is not confirmed. Stock is not released twice.

### 4.5 Reservation TTL

On reserve, `expires_at = now + RESERVATION_TTL`. The Inventory scheduler releases expired `RESERVED` rows. Checkout on that reservation returns `409`.

Confirm and expiry race each other. Both update with `WHERE status = 'RESERVED'`. **Only one** wins.

---

## 5. LLD — stock accounting

One row per `(store_id, product_id)`.

```
seed_stock = available + reserved + confirmed_qty
```

This invariant stays true after every successful transaction. Oversell is when `confirmed_qty > seed_stock` or `available < 0`.

| Action | available | reserved | confirmed_qty | Reservation |
|---|---|---|---|---|
| Seed 10 | 10 | 0 | 0 | — |
| Reserve 1 | 9 | 1 | 0 | `RESERVED` till TTL |
| Confirm | 9 | 0 | 1 | `CONFIRMED` |
| Release / expire | 10 | 0 | 0 | `RELEASED` or `EXPIRED` |

The full qty is reserved. If available is 3 and qty 5 arrives, nothing is deducted; the response is `409`.

### Atomic reserve (one transaction)

```sql
START TRANSACTION;

UPDATE inventory
SET available = available - ?,
    reserved  = reserved  + ?,
    version   = version   + 1
WHERE store_id = ?
  AND product_id = ?
  AND available >= ?;

-- 0 rows => rollback, 409 SOLD_OUT

INSERT INTO reservations (id, store_id, product_id, user_id, qty, status, expires_at)
VALUES (?, ?, ?, ?, ?, 'RESERVED', ?);

INSERT INTO outbox (event_id, event_type, aggregate_id, sequence_no, payload, status)
VALUES (?, 'inventory.reserved', ?, ?, ?, 'PENDING');

COMMIT;
```

The `UPDATE` takes the row lock. The outbox is in the **same commit**. There is no dual write.

Confirm:

```sql
UPDATE reservations
SET status = 'CONFIRMED'
WHERE id = ? AND status = 'RESERVED';
-- 0 rows => 409, do not touch stock

UPDATE inventory
SET reserved = reserved - ?,
    confirmed_qty = confirmed_qty + ?,
    version = version + 1
WHERE store_id = ? AND product_id = ? AND reserved >= ?;
```

Release / expire: change reservation status only when it is `RESERVED`, then `available += qty`, `reserved -= qty`.

Do not expect 3,000 successful writes/sec on a hot row. MySQL will keep the count correct. Extra traffic is shed with `429`.

---

## 6. Tables

Full DDL: [`db/schema.sql`](db/schema.sql).

| Database | Tables | Job |
|---|---|---|
| `inventory` | `inventory`, `reservations`, `outbox` | Stock, holds, stock events |
| `checkout` | `orders`, `idempotency`, `processed_webhooks`, `outbox` | Orders, retry safety, webhook safety |
| `catalog` | `product_view`, `processed_events` | Read model + consumer idempotency |
| `payment` | `payments` | One payment per order |
| `notification` | `notifications` | One row per consumed `order.*` event |

Order status: `PENDING_PAYMENT` → `CONFIRMED` | `FAILED` | `CANCELLED`.

---

## 7. Required APIs

Full request and response shapes: [`docs/openapi.yaml`](docs/openapi.yaml). The Gateway forwards these to the services.

| API | Design rule |
|---|---|
| `POST /api/eval/setup` | Seeds stock and users. Graders send only `store_id`, `product_id`, `stock`, `users` |
| `POST /api/cart/reserve` | Bearer token. Sold out `409`. Spike `429` + `Retry-After` |
| `POST /api/checkout` | `Idempotency-Key` required. Same key returns the first order |
| `GET /api/orders/:id` | Stays `PENDING_PAYMENT` until webhook or timeout |
| `POST /api/payments/webhook` | HMAC over the raw body. Duplicate `event_id` is ignored |
| `GET /api/stores/:storeId/products` | Catalog read model + Redis cache, TTL 15s |

Webhook secret on this deploy: `whsec_aiopen_r2_test`. Timestamp skew default is 300 seconds.

Eval-only `POST /api/eval/config` `{ "reserve_max_inflight": 1 }` is for the local waiting-room case. It is not part of the required setup body.

---

## 8. Events

Full payloads: [`docs/events.md`](docs/events.md).

Redis Stream: `blinkut.events`. One field: `data` = the event JSON.

The payload is an **absolute snapshot**, not a delta. Catalog applies `sequence_no` only when it is greater than the last sequence for that aggregate. Duplicate and older events are skipped.

| event_type | Publisher | Consumer |
|---|---|---|
| `inventory.seeded` / `reserved` / `confirmed` / `released` | Inventory | Catalog |
| `order.pending` / `confirmed` / `failed` / `cancelled` | Checkout | Notification |

Publisher:

1. Read pending outbox rows
2. `XADD blinkut.events`
3. Mark `PUBLISHED`

If the process crashes after the `XADD`, the event can be sent twice. The consumer is idempotent by `event_id`.

**Ordering per product:** Catalog applies a snapshot only when `sequence_no` increases.

### Replay

`POST /api/eval/replay` on Catalog `:8083`:

1. Clear `product_view` and `processed_events`.
2. Read `blinkut.events` from the start.
3. Apply snapshots in sequence order.

---

## 9. Checkout saga

```mermaid
stateDiagram-v2
  [*] --> PENDING_PAYMENT: reservation valid, payment created
  PENDING_PAYMENT --> CONFIRMED: webhook SUCCEEDED + inventory confirm
  PENDING_PAYMENT --> FAILED: webhook FAILED + inventory release
  PENDING_PAYMENT --> CANCELLED: timeout + inventory release
  CONFIRMED --> [*]
  FAILED --> [*]
  CANCELLED --> [*]
```

Every step is in the DB. After a process restart, the scheduler looks at unfinished `PENDING_PAYMENT` orders again. If timeout has already passed, compensate. If the webhook is already in `processed_webhooks`, skip.

Compensation itself is idempotent: release runs only on `RESERVED`.

---

## 10. Spike protection

| Layer | Rule | Response |
|---|---|---|
| Per-user rate | Redis counter, 1 second window | `429`, `Retry-After: 1` |
| Inflight cap | Default `RESERVE_MAX_INFLIGHT` = 200 | `429`, `Retry-After: 1` |
| Waiting room | When the cap is hit, user waits on `wait:{store}:{product}` | Body has `waiting_room: true`, `position` |

The Catalog path makes no HTTP call to Inventory. On cache miss, Catalog reads **its own** `product_view`. Even if Inventory is returning `500`, products still return `200`.
