# Blinkut Flash Sale — HLD & LLD

Festival night, 8 PM. Blinkut drops 50,000 units of 20 hot products across 500 dark stores. Last year three things broke:

- **9% oversell** — more orders were confirmed than stock existed, then cancelled.
- **Checkout collapsed at ~3,000 requests/sec.**
- **App stock lagged the shelves by minutes.**

This design must ensure that during the spike **not a single extra unit is sold**, checkout stays idempotent, and catalog stock is correct within seconds.

This document is the original design. The implemented system is documented in [`README.md`](README.md) and [`ARCHITECTURE.md`](ARCHITECTURE.md).

Live public API: `http://8.231.122.220:8080`  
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

## 2. Stack — what to use, and why

The machine already has **Java 17** and **MySQL 8**. Maven is at `C:\apache-maven-3.9.12-bin\apache-maven-3.9.12`. Redis and Docker are not running yet. Redis (broker + cache) is required before code. Docker Compose comes later for full deployment.

| Piece | Choice | Job |
|---|---|---|
| Language | Java 17 | Already installed |
| API | Spring Boot 3.3.x | Separate services, same style |
| DB access | Spring JDBC | Atomic stock `UPDATE` directly in SQL |
| Migrations | Flyway | Each service creates its own schema |
| Database | MySQL 8, **InnoDB** | Inventory, orders, outbox. Row locks come from here |
| Cache, rate limit, waiting room, auth tokens | Redis | Protects Catalog from a MySQL stampede |
| Event backbone | **Redis Streams** | Allowed by the brief. Ordered by product key, light locally |
| Service-to-service | REST + internal API key | Checkout calls inventory and payment |
| Public entry | Spring Cloud Gateway, port **8080** | All required URLs on one host |
| API doc | `docs/openapi.yaml` (can also be generated with springdoc) | M1 |
| Load | k6 | M6 |
| Metrics | Micrometer + Prometheus + Grafana | RED metrics, dashboard |
| Logs | Logback JSON (`logstash-logback-encoder`) + `correlation_id` | M7 |
| AI ops | Small `ops-copilot` service | From logs + metrics: "why did checkout errors spike at 20:03?" |
| Run | First jars on the host + local MySQL/Redis. Later Docker Compose | Local cases without a cluster |

**Where MySQL is used:** stock, reservations, orders, idempotency, outbox.  
**Where Redis is used:** catalog cache, rate limit, waiting room, bearer tokens, event stream, chaos flag, DLQ stream.  
**MySQL is not the event bus.** The outbox is written in MySQL, and the publisher puts it on the Redis Stream.

### Repo layout (when code starts)

```
blinkut-flash-sale/
  DESIGN.md
  docs/openapi.yaml
  docs/events.md
  docker-compose.yml
  pom.xml                      # parent
  common/                      # correlation id, signature, event envelope
  gateway/                     # :8080
  inventory-service/           # :8081
  checkout-service/            # :8082
  catalog-service/             # :8083
  notification-worker/         # :8084
  payment-mock/                # :8085
  ops-copilot/                 # :8086
  loadtest/flash.js
  scripts/test-local-cases.ps1
```

One MySQL instance, separate databases: `inventory`, `checkout`, `catalog`, `notification`, `payment`, `ops`.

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
    OPS[Ops copilot]
  end

  MYSQL[(MySQL InnoDB)]

  Client --> GW
  GW --> INV
  GW --> CHK
  GW --> CAT
  CHK --> INV
  CHK --> PAY
  PAY -->|signed webhook| GW
  INV --> MYSQL
  CHK --> MYSQL
  CAT --> MYSQL
  INV -->|outbox publisher| REDIS
  CHK -->|outbox publisher| REDIS
  REDIS --> CAT
  REDIS --> NOTE
  INV --> OPS
  CHK --> OPS
```

### Service ownership

| Service | Source of truth | Public API |
|---|---|---|
| **Gateway** | Nothing. Auth, correlation id, route | All `/api/**` |
| **Inventory** | `available`, `reserved`, `confirmed_qty`, reservations | `POST /api/cart/reserve`, `POST /api/eval/setup` |
| **Checkout** | Orders, idempotency, saga state | `POST /api/checkout`, `GET /api/orders/:id`, `POST /api/payments/webhook` |
| **Payment mock** | Payment intents | Internal only. Sends the webhook outward |
| **Catalog** | Read model. Does **not** call Inventory synchronously | `GET /api/stores/:storeId/products` |
| **Notification** | Notification log | No public URL |
| **Ops copilot** | Log/metric reads | `POST /api/ops/ask` |

Catalog and Inventory communicate only through events. So if Inventory is slow, the product list still stays up (M5).

### Auth

- `POST /api/eval/setup` is open only when `EVAL_ENDPOINTS_ENABLED=true`. Otherwise `404`.
- Setup creates users and writes `auth:token:{token} -> {userId}` in Redis.
- Other client APIs: `Authorization: Bearer <token>`.
- The payment webhook does not use a bearer token. It uses `X-Signature`.
- Services send `X-Internal-Key` to each other.
- The Gateway attaches `X-Correlation-Id` on every request. Services keep it in MDC and forward it.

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

  P->>G: POST /api/payments/webhook (signed, delayed)
  G->>K: verify signature
  K->>I: confirm
  I->>R: inventory.confirmed
  K->>R: order.confirmed
  R->>Cat: available snapshot

  C->>G: GET /api/orders/:id
  G-->>C: CONFIRMED
```

### 4.2 Two people, last unit

Both send `POST /api/cart/reserve` at the same time. MySQL InnoDB locks that **one row**. The first transaction updates when `available >= qty`. The second gets `0 rows` and returns `409 SOLD_OUT`. Stock does not go negative.

### 4.3 Payment fail

The webhook arrives as `FAILED`. Checkout asks Inventory to release: `reserved` goes down, `available` comes back. Order `FAILED`. Events `order.failed` + `inventory.released`. The notification worker tells the customer it failed.

### 4.4 Webhook timeout

On `TIMEOUT`, the payment mock does **not** send a webhook. Checkout's scheduler looks at `PENDING_PAYMENT` orders every few seconds. After `PAYMENT_TIMEOUT` (~3s locally, ~2 min on festival night) it compensates: release + order `CANCELLED`.

If the webhook arrives late, the reservation is no longer `RESERVED`. Confirm returns `409`. The order is not confirmed. Stock is not released twice.

### 4.5 Reservation TTL

On reserve, `expires_at = now + RESERVATION_TTL`. The Inventory scheduler releases expired `RESERVED` rows. Checkout on that reservation returns `409 RESERVATION_EXPIRED`.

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

SELECT available, reserved, confirmed_qty, seed_stock, version
FROM inventory
WHERE store_id = ? AND product_id = ?
FOR UPDATE;

INSERT INTO reservations (id, store_id, product_id, user_id, qty, status, expires_at)
VALUES (?, ?, ?, ?, ?, 'RESERVED', ?);

INSERT INTO outbox (event_id, event_type, aggregate_id, sequence_no, payload, status)
VALUES (?, 'inventory.reserved', ?, ?, ?, 'PENDING');

COMMIT;
```

The `UPDATE` takes the row lock. The `SELECT` in the same transaction reads **those same** numbers, so another request cannot change them in between. The outbox is in the **same commit**. There is no dual write.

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

Do not expect 3,000 successful writes/sec on a hot row. MySQL will keep the count correct. Extra traffic should be shed with `429`. That is what the brief accepts.

On deadlock, retry 3 short times.

---

## 6. LLD — tables

### inventory DB

```sql
CREATE TABLE inventory (
  store_id       VARCHAR(64)  NOT NULL,
  product_id     VARCHAR(64)  NOT NULL,
  available      INT          NOT NULL,
  reserved       INT          NOT NULL,
  confirmed_qty  INT          NOT NULL,
  seed_stock     INT          NOT NULL,
  version        BIGINT       NOT NULL,
  PRIMARY KEY (store_id, product_id)
) ENGINE=InnoDB;

CREATE TABLE reservations (
  id           CHAR(36)     NOT NULL PRIMARY KEY,
  store_id     VARCHAR(64)  NOT NULL,
  product_id   VARCHAR(64)  NOT NULL,
  user_id      VARCHAR(64)  NOT NULL,
  qty          INT          NOT NULL,
  status       VARCHAR(16)  NOT NULL,  -- RESERVED, CONFIRMED, RELEASED, EXPIRED
  expires_at   DATETIME(3)  NOT NULL,
  created_at   DATETIME(3)  NOT NULL,
  updated_at   DATETIME(3)  NOT NULL,
  KEY idx_expiry (status, expires_at),
  KEY idx_store_product (store_id, product_id)
) ENGINE=InnoDB;

CREATE TABLE outbox (
  id            BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
  event_id      CHAR(36)     NOT NULL,
  event_type    VARCHAR(64)  NOT NULL,
  aggregate_id  VARCHAR(140) NOT NULL,   -- storeId:productId
  sequence_no   BIGINT       NOT NULL,
  payload       JSON         NOT NULL,
  status        VARCHAR(16)  NOT NULL,   -- PENDING, CLAIMED, PUBLISHED
  claimed_at    DATETIME(3)  NULL,
  published_at  DATETIME(3)  NULL,
  created_at    DATETIME(3)  NOT NULL,
  UNIQUE KEY uq_event (event_id),
  KEY idx_pub (status, id)
) ENGINE=InnoDB;
```

Checkout DB uses the same `outbox` shape. Orders are separate:

```sql
CREATE TABLE orders (
  id               CHAR(36)     NOT NULL PRIMARY KEY,
  reservation_id   CHAR(36)     NOT NULL,
  store_id         VARCHAR(64)  NOT NULL,
  product_id       VARCHAR(64)  NOT NULL,
  user_id          VARCHAR(64)  NOT NULL,
  qty              INT          NOT NULL,
  status           VARCHAR(24)  NOT NULL,
  payment_id       VARCHAR(64)  NULL,
  idempotency_key  VARCHAR(128) NOT NULL,
  created_at       DATETIME(3)  NOT NULL,
  updated_at       DATETIME(3)  NOT NULL,
  UNIQUE KEY uq_idem (idempotency_key),
  UNIQUE KEY uq_reservation (reservation_id)
) ENGINE=InnoDB;

CREATE TABLE idempotency (
  idem_key       VARCHAR(128) NOT NULL PRIMARY KEY,
  request_hash   CHAR(64)     NOT NULL,
  http_status    INT          NOT NULL,   -- 0 = in progress
  response_body  TEXT         NOT NULL,
  created_at     DATETIME(3)  NOT NULL
) ENGINE=InnoDB;

CREATE TABLE processed_webhooks (
  event_id    CHAR(36) NOT NULL PRIMARY KEY,
  order_id    CHAR(36) NOT NULL,
  created_at  DATETIME(3) NOT NULL
) ENGINE=InnoDB;
```

Order status: `PENDING_PAYMENT` → `CONFIRMED` | `FAILED` | `CANCELLED`.

Catalog read model:

```sql
CREATE TABLE product_view (
  store_id      VARCHAR(64) NOT NULL,
  product_id    VARCHAR(64) NOT NULL,
  name          VARCHAR(128) NOT NULL,
  available     INT NOT NULL,
  reserved      INT NOT NULL,
  confirmed_qty INT NOT NULL,
  sequence_no   BIGINT NOT NULL,
  updated_at    DATETIME(3) NOT NULL,
  PRIMARY KEY (store_id, product_id)
) ENGINE=InnoDB;

CREATE TABLE processed_events (
  event_id CHAR(36) NOT NULL PRIMARY KEY
) ENGINE=InnoDB;
```

---

## 7. LLD — required APIs

The Gateway forwards these to the services. Keep the shapes the same as the grader tests.

### `POST /api/eval/setup`

Env: `EVAL_ENDPOINTS_ENABLED=true`.

Request:

```json
{ "store_id": "s1", "product_id": "p1", "stock": 10, "users": 3 }
```

Response:

```json
{
  "users": [
    { "id": "u_1", "token": "tok_..." },
    { "id": "u_2", "token": "tok_..." },
    { "id": "u_3", "token": "tok_..." }
  ]
}
```

Stock is seeded (`available = stock`, reserved 0, confirmed 0). Old reservations for that product should be replaced for tests, otherwise the next case will see dirty stock. Event `inventory.seeded` updates Catalog.

### `POST /api/cart/reserve`

Header: `Authorization: Bearer <token>`

```json
{ "store_id": "s1", "product_id": "p1", "qty": 1 }
```

`200`:

```json
{ "reservation_id": "9f0c..." }
```

| Case | HTTP |
|---|---|
| Sold out, or qty larger than available | `409` |
| Shed load / waiting room | `429` + header `Retry-After: 1` |
| No / bad token | `401` |
| Product not seeded | `404` |
| qty < 1 | `400` |

### `POST /api/checkout`

Header: `Idempotency-Key: <client key>` (required), Bearer token.

```json
{ "reservation_id": "9f0c..." }
```

`200`:

```json
{
  "id": "order-uuid",
  "status": "PENDING_PAYMENT",
  "reservation_id": "9f0c...",
  "store_id": "s1",
  "product_id": "p1",
  "qty": 1
}
```

| Case | HTTP |
|---|---|
| Key missing | `400` |
| Same key + same body | previous response, no new order |
| Same key + different body | `409` |
| Reservation expired / released / belongs to another user | `409` |
| Payment create fail | order `FAILED`, reservation released |

Idempotency: first insert `idem_key` (`http_status = 0`). On a duplicate key, the second request reads until the first response is written. The unique key catches the race.

Optional header for local tests, only when eval is on: `X-Payment-Outcome: SUCCESS | FAIL | TIMEOUT`. If graders do not send this header, the payment mock decides from `PAYMENT_FAIL_RATE` (local default `0`, so the normal path confirms).

### `GET /api/orders/:id`

Bearer token. After payment:

```json
{ "id": "order-uuid", "status": "CONFIRMED", "reservation_id": "...", "store_id": "s1", "product_id": "p1", "qty": 1 }
```

Status stays `PENDING_PAYMENT` until the webhook or timeout.

### `POST /api/payments/webhook`

Header:

```
X-Signature: t=<unix seconds>,v1=<hex HMAC-SHA256(secret, "<t>.<raw body>")>
```

Secret on deployment: `whsec_aiopen_r2_test`.

HMAC is over the **raw body bytes**, not over re-serialized JSON. Hex is lowercase. Timestamp skew default is 300 seconds (`WEBHOOK_TOLERANCE_SECONDS`).

Body:

```json
{
  "event_id": "evt-uuid",
  "payment_id": "pay-uuid",
  "order_id": "order-uuid",
  "reservation_id": "9f0c...",
  "status": "SUCCEEDED"
}
```

`status` = `SUCCEEDED` or `FAILED`.

| Case | Result |
|---|---|
| Bad signature | `401`, stock unchanged |
| Same `event_id` again | `200`, no second confirm |
| `SUCCEEDED` | confirm inventory, order `CONFIRMED` |
| `FAILED` | release inventory, order `FAILED` |
| Order already `CANCELLED` | `200`, do not confirm |

### `GET /api/stores/:storeId/products`

Bearer token. Catalog read model + Redis cache.

```json
{
  "store_id": "s1",
  "products": [
    {
      "product_id": "p1",
      "name": "Flash p1",
      "available": 9,
      "reserved": 1,
      "confirmed_qty": 0,
      "updated_at": "2026-12-21T14:30:00Z"
    }
  ]
}
```

Cache key `catalog:{storeId}`, TTL 15s. Delete the key as soon as an Inventory event arrives. The next read takes a fresh snapshot from the DB.

---

## 8. LLD — events

Envelope of every event:

```json
{
  "event_id": "uuid",
  "event_type": "inventory.reserved",
  "occurred_at": "2026-12-21T14:30:00.000Z",
  "aggregate_id": "s1:p1",
  "sequence_no": 4,
  "correlation_id": "uuid",
  "payload": {}
}
```

Redis Stream: `blinkut.events`. One field: `data` = the JSON above.

The payload is an **absolute snapshot**, not a delta. Catalog applies `sequence_no` only when it is greater than the last sequence for that aggregate. Duplicate and older events are skipped. On replay, clear the read model and read the stream from the start.

| event_type | When | payload (extra fields) |
|---|---|---|
| `inventory.seeded` | eval setup | store_id, product_id, available, reserved, confirmed_qty, seed_stock |
| `inventory.reserved` | reserve | + reservation_id, user_id, qty, expires_at |
| `inventory.confirmed` | payment success | + reservation_id, order_id, qty |
| `inventory.released` | fail, timeout, TTL | + reservation_id, reason (`PAYMENT_FAILED` / `TIMEOUT` / `EXPIRED`) |
| `order.pending` | checkout start | order_id, reservation_id, store_id, product_id, qty, user_id |
| `order.confirmed` | webhook success | + payment_id |
| `order.failed` | webhook fail | + reason |
| `order.cancelled` | timeout compensation | + reason `PAYMENT_TIMEOUT` |

Publisher is one thread, in `outbox.id` order:

1. `SELECT ... WHERE status='PENDING' ORDER BY id LIMIT 20 FOR UPDATE SKIP LOCKED`
2. status `CLAIMED`
3. commit
4. `XADD blinkut.events`
5. status `PUBLISHED`

If the process crashes after step 4, the event can be sent twice. The consumer is idempotent by `event_id`. A reaper moves `CLAIMED` rows older than 30s back to `PENDING`.

**Ordering per product:** one publisher is FIFO, and Catalog applies a snapshot only when `sequence_no` increases. Consumer concurrency on Catalog is **1**.

### Consumers

- **Catalog:** seeded / reserved / confirmed / released. Read model + cache invalidate.
- **Notification:** order.confirmed / failed / cancelled. Row insert, JSON log.
- Both keep `processed_events.event_id` unique.

### Replay (M4)

`POST /api/eval/replay` (eval flag):

1. Clear `product_view` and `processed_events`.
2. `XRANGE blinkut.events` from the start.
3. Apply snapshots in sequence order.

### DLQ (G2)

If a handler fails 3 times, `XADD` the message to `blinkut.events.dlq` and `ACK` the original, so one poison message does not block a product's line.

`POST /api/ops/dlq/replay` reads the DLQ, applies again, then removes the entry.

### Chaos (G1)

`POST /api/eval/chaos` body `{ "target": "catalog-consumer", "action": "pause" | "resume" }`.

Redis flag. A paused consumer does not read the stream. Events stay on the stream. On resume it catches up. Test: pause → reserve → catalog still shows old stock → resume → new stock.

---

## 9. LLD — checkout saga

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

## 10. LLD — spike protection (M5)

Three layers. Normal local cases do not hit these. Hammer tests do.

| Layer | Rule | Response |
|---|---|---|
| Per-user rate | Redis counter, 1 second window, default 30 reserve/sec/user | `429`, `Retry-After: 1` |
| Inflight cap | Reserve count in that second > `RESERVE_MAX_INFLIGHT` (default 200) | `429`, `Retry-After: 1` |
| Waiting room | When the cap is hit, put user id in list `wait:{store}:{product}` | Body has `waiting_room: true`, `position` |

The Catalog path makes no HTTP call to Inventory. On cache miss, Catalog reads **its own** `product_view`. Even if Inventory is returning `500`, products still return `200`.

Backpressure: Inventory Tomcat threads are limited, DB pool is limited. If the pool is exhausted, return `429`, not a pile of `500`.

Eval-only `POST /api/eval/config` `{ "reserve_max_inflight": 1 }` for the local 429 case. Do not require extra fields in the required setup body. Graders will send only `store_id, product_id, stock, users`.

---

## 11. Observability and AI ops (M7)

Every log line is JSON:

```json
{
  "timestamp": "2026-12-21T14:33:00.000Z",
  "level": "ERROR",
  "service": "checkout-service",
  "correlation_id": "c-123",
  "order_id": "ord-1",
  "error_code": "PAYMENT_FAILED",
  "message": "webhook status FAILED"
}
```

RED metrics (Micrometer), every service `/actuator/prometheus`:

- `http_server_requests_seconds_count` — rate
- status `5xx` / business error counter — errors
- `http_server_requests_seconds` histogram — duration, p95

Prometheus scrapes. Grafana dashboard: checkout RPS, 5xx, p95, reserve 409 vs 200, oversell gauge.

Oversell gauge:

```
oversell = max(0, confirmed_qty - seed_stock)
```

Eval read: `GET /api/eval/invariant?store_id&product_id` → `{ seed, available, reserved, confirmed, oversell }`. k6 asserts this at the end.

### Ops copilot

`POST /api/ops/ask`

```json
{ "question": "why did checkout errors spike at 20:03?" }
```

The copilot should still answer without an LLM key, so local tests are not blocked:

1. Extract `HH:mm` from the question. Window ±2 min. Match time against UTC log timestamps (also accept local zone).
2. Group `logs/checkout-service.json` in that window by `ERROR` or `error_code`.
3. Read checkout error rate for that minute from Prometheus, if it is up.
4. Answer with evidence: which `error_code`, how many times, sample `correlation_id`s.

Example answer: "Checkout errors rose at 20:03 because of 142 `PAYMENT_FAILED` and 11 `INVENTORY_TIMEOUT`. Sample correlation ids: ..."

---

## 12. Load test (M6)

`loadtest/flash.js` (k6), against deployment / local gateway:

1. `POST /api/eval/setup` stock = 200, users = 50.
2. VU users use their tokens for `reserve` → `checkout` (`X-Payment-Outcome: SUCCESS`).
3. Treat sold-out `409` as a business result, not a script error.
4. At the end, invariant: `oversell == 0` and `confirmed <= 200`.
5. Report: http_reqs rate, `http_req_duration` p95, error rate (5xx + unexpected), oversell.

The grader will rerun a smaller version. The script must be configurable: `BASE_URL`, `STOCK`, `VUS`.

---

## 13. Local test cases

All of these run on the public Gateway, eval on, payment delay ~300ms, reservation TTL 2s for one case, otherwise 2 min.

Live: `http://8.231.122.220:8080`  
Local: `http://localhost:8080`

| # | Case | How | Pass |
|---|---|---|---|
| 1 | Setup | stock 10, users 2 | 2 tokens, stock 10 |
| 2 | Reserve | qty 1 | `reservation_id`, available 9 |
| 3 | Sold out | stock 1, two reserves | first 200, second `409` |
| 4 | Oversell hammer | stock 20, 100 parallel reserve | exactly 20 ids, rest 409, available 0, confirmed 0, oversell 0 |
| 5 | Auth | reserve without token | `401` |
| 6 | Checkout key missing | no Idempotency-Key | `400` |
| 7 | Happy pay | outcome SUCCESS, then poll order | `CONFIRMED`, confirmed_qty 1 |
| 8 | Idempotent checkout | same key twice | same `id`, only one order |
| 9 | Key reuse, different body | same key, another reservation | `409` |
| 10 | Payment fail | outcome FAIL | `FAILED`, available restored |
| 11 | Timeout | outcome TIMEOUT, wait 3s | `CANCELLED`, stock restored |
| 12 | Bad signature | webhook with wrong HMAC | `401`, order pending, then cancel on timeout |
| 13 | Duplicate webhook | same event_id twice | only one confirm |
| 14 | Late webhook | timeout first, then SUCCEEDED | order stays cancelled, stock released only once |
| 15 | TTL | TTL 2s, wait, checkout | `409`, stock restored |
| 16 | Catalog lag | poll products after reserve | available matches the event number within 5s |
| 17 | Replay | replay endpoint | product_view rebuilt from the stream |
| 18 | Catalog up | chaos makes inventory `/api` 500 | products still `200` |
| 19 | Waiting room | inflight cap 1, 5 parallel reserve | some `429` + `Retry-After` |
| 20 | Chaos consumer | pause, reserve, resume | catalog old during pause, new after resume |
| 21 | DLQ | poison event, then replay | went to DLQ, processed after replay |
| 22 | Ops question | some FAIL webhooks, then ask in 20:03 style | answer contains `PAYMENT_FAILED` and count |
| 23 | Invariant | after case 4 | `available + reserved + confirmed = seed` |

Case 4 is the most important. That is M2.

---

## 14. Config (local)

| Env | Local value |
|---|---|
| `EVAL_ENDPOINTS_ENABLED` | `true` |
| `WEBHOOK_SECRET` | `whsec_aiopen_r2_test` |
| `INTERNAL_API_KEY` | `dev-internal-key` |
| `RESERVATION_TTL_SECONDS` | `120` (2 in the TTL case) |
| `PAYMENT_DELAY_MS` | `300` |
| `PAYMENT_TIMEOUT_SECONDS` | `3` |
| `PAYMENT_FAIL_RATE` | `0` |
| `RESERVE_MAX_INFLIGHT` | `200` |
| `WEBHOOK_TOLERANCE_SECONDS` | `300` |
| MySQL | `localhost:3306`, databases listed above |
| Redis | `localhost:6379` |

---

## 15. Write code later in this order

Do not write it yet. When starting:

1. Parent POM, common (correlation, HMAC, event envelope), docker/local infra notes.
2. Inventory: schema, atomic reserve/confirm/release, TTL job, outbox publisher, eval setup.
3. Run cases 1–4 and 15 first. Do not move on until oversell is 0.
4. Payment mock + checkout saga + webhook + idempotency. Cases 6–14.
5. Catalog consumer, cache, replay. Cases 16–18.
6. Gateway auth + rate limit + waiting room. Cases 5, 19.
7. Notification, chaos, DLQ. Cases 20–21.
8. JSON logs, Prometheus, Grafana JSON, ops copilot. Case 22.
9. k6. Load like case 4, oversell 0 in the report.

---

## 16. Bonus, later

- **Nearest store:** if reserve returns `409`, checkout tries other stores' `available` for the nearest store (store id list + distance table). Lock the second row without releasing the first reservation. One order only.
- **Restock:** velocity from `confirmed_qty` / time. Suggest restock when `available < velocity * lead_time`.
- **Helm:** Deployment + Service for each service, MySQL/Redis dependency, `EVAL_ENDPOINTS_ENABLED` value.

This comes after M1–M7. In the core, oversell, saga, outbox, and local cases come first.
