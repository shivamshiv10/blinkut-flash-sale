# Blinkut Flash Sale — Walkthrough and live test cases

Use this file for the 20-minute code walkthrough. Current live public API is `https://8-231-122-220.nip.io`. Earlier live checks on 24 Dec 2026 used `http://8.231.122.220:8080`.

There is no website UI. Open health in the browser. Run every other case in Postman or curl, then screenshot the request and the response.

Live public API: `https://8-231-122-220.nip.io`  
GitHub: `https://github.com/shivamshiv10/blinkut-flash-sale`  
Health: `https://8-231-122-220.nip.io/actuator/health`

---

## 1. What to say in 3 lines

Blinkut Flash Sale is a backend for a festival drop. Users reserve limited stock, checkout, and pay. The system must not sell more units than exist, must not create two orders for the same checkout key, and must show catalog stock within seconds.

Stack: Java 17, Spring Boot, MySQL, Redis Streams, Docker Compose, public Gateway on port 8080.

---

## 2. 20-minute walkthrough order

1. Problem: last year oversell, checkout collapse, catalog lag.
2. Open `ARCHITECTURE.md` simple charts: public path, buy flow, async events.
3. Show live health `UP`.
4. Walk one purchase: setup → reserve → checkout → webhook → `CONFIRMED`.
5. Explain stock SQL: `UPDATE ... WHERE available >= qty`.
6. Explain saga: SUCCESS confirm, FAIL/TIMEOUT release.
7. Explain outbox: MySQL first, then Redis stream.
8. Explain spike: rate limit, waiting room, catalog cache.
9. Show k6 report: oversell `0`.
10. Answer the four interview questions in section 4.

You must be able to explain every submitted line. If asked about a file, open that service README.

---

## 3. Services

| Service | Port | Owns |
|---|---|---|
| Gateway | 8080 | Public routes only |
| Inventory | 8081 | Stock, reservations, TTL |
| Checkout | 8082 | Orders, idempotency, webhook, saga |
| Catalog | 8083 | Product read model + cache |
| Notification | 8084 | Order notification rows |
| Payment mock | 8085 | Fake payment + signed webhook |

MySQL is the source of truth. Redis holds tokens, rate limits, waiting room, catalog cache, and the event stream `blinkut.events`.

Public APIs, all through Gateway:

| API | Auth |
|---|---|
| `POST /api/eval/setup` | none, eval only |
| `POST /api/cart/reserve` | Bearer token |
| `POST /api/checkout` | Bearer token + `Idempotency-Key` |
| `GET /api/orders/{id}` | Bearer token |
| `POST /api/payments/webhook` | `X-Signature` |
| `GET /api/stores/{storeId}/products` | Bearer token |

JSON is snake_case: `store_id`, `product_id`, `reservation_id`.

---

## 4. Four questions they will ask

**Consistency.** Stock is strongly consistent in MySQL InnoDB. Two reserves cannot both take the last unit. Catalog is eventually consistent and catches up within seconds from Redis events.

**Hardest race.** Two users reserve the last unit at the same time. The InnoDB row lock lets one `UPDATE` succeed. The other gets `0` rows and `409 SOLD_OUT`. Confirm and TTL expiry also race on `WHERE status = 'RESERVED'`. Only one wins.

**Why Redis Streams.** Redis is already used for tokens, cache, and rate limits. The brief allows Redis Streams. Kafka is heavier than this VM needs. Events are not written only to Redis: Inventory and Checkout write an outbox row in the same MySQL commit, then publish.

**What breaks first at 10x.** One hot product row in MySQL. Extra traffic is shed with per-user `429` and the waiting room, so the stock row is not stampeded.

---

## 5. Buy flow to explain

1. `POST /api/eval/setup` seeds stock and creates tokens in Redis.
2. `POST /api/cart/reserve` holds stock. Reservation TTL is 120 seconds.
3. `POST /api/checkout` creates `PENDING_PAYMENT` and starts payment mock.
4. Payment mock later sends a signed webhook to Checkout.
5. `SUCCEEDED` → confirm reservation → order `CONFIRMED`.
6. `FAILED` → release stock → order `FAILED`.
7. `TIMEOUT` → no webhook → Checkout cancels → order `CANCELLED` → stock back.
8. Catalog reads `product_view`, not live Inventory HTTP.

Stock invariant:

```text
seed_stock = available + reserved + confirmed_qty
```

---

## 6. Live test cases

Base URL for every call:

```text
https://8-231-122-220.nip.io
```

After every case, screenshot the URL, headers, body, status code, and response.

Use a **new** `product_id` and a **new** `Idempotency-Key` for each run. Old keys return the old order.

### Case 1 — Health

Browser:

```text
GET https://8-231-122-220.nip.io/actuator/health
```

Pass: `{"status":"UP"}`  
Live 24 Dec: **PASS**

### Case 2 — Setup

```http
POST /api/eval/setup
Content-Type: application/json

{
  "store_id": "s1",
  "product_id": "p-demo-1",
  "stock": 10,
  "users": 2
}
```

Pass: `200`, two users with `id` and `token`.  
Copy one token. Later calls use `Authorization: Bearer <token>`.  
Live 24 Dec: **PASS**

### Case 3 — Catalog after setup

```http
GET /api/stores/s1/products
Authorization: Bearer <token>
```

Pass: product `p-demo-1` has `available: 10`. Wait 1–2 seconds if the event is still in flight.  
Live 24 Dec: **PASS**

### Case 4 — Catalog without token

```http
GET /api/stores/s1/products
```

Pass: `401`  
Live 24 Dec: **PASS**

### Case 5 — Reserve without token

```http
POST /api/cart/reserve
Content-Type: application/json

{
  "store_id": "s1",
  "product_id": "p-demo-1",
  "qty": 1
}
```

Pass: `401`  
Live 24 Dec: **PASS**

### Case 6 — Reserve success

Same body as Case 5, plus `Authorization: Bearer <token>`.

Pass: `200` and `reservation_id`.  
Live 24 Dec: **PASS**

### Case 7 — Catalog after reserve

`GET /api/stores/s1/products` with the same token.

Pass: `available` is `9` within seconds.  
Live 24 Dec: **PASS**

### Case 8 — Last unit, sold out

Setup `stock: 1`, `users: 2`, new product id. Both users reserve qty 1.

Pass: first `200`, second `409` with `SOLD_OUT`.  
Live 24 Dec: **PASS**

### Case 9 — Checkout without Idempotency-Key

Reserve first, then:

```http
POST /api/checkout
Authorization: Bearer <token>
Content-Type: application/json

{
  "reservation_id": "<from reserve>"
}
```

Pass: `400`  
Live 24 Dec: **PASS**

### Case 10 — Happy path SUCCESS

```http
POST /api/checkout
Authorization: Bearer <token>
Idempotency-Key: checkout-demo-1
X-Payment-Outcome: SUCCESS
Content-Type: application/json

{
  "reservation_id": "<from reserve>"
}
```

Then poll:

```http
GET /api/orders/<order_id>
Authorization: Bearer <token>
```

Pass: checkout `200`, then order `CONFIRMED`.  
Live 24 Dec: **PASS**

### Case 11 — Same Idempotency-Key twice

Repeat Case 10 with the **same** key and same body.

Pass: same order `id`. No second order.  
Live 24 Dec: **PASS**

### Case 12 — Payment FAIL

New setup, reserve, checkout with `X-Payment-Outcome: FAIL`. Poll order. Then catalog.

Pass: order `FAILED`, catalog `available` restored.  
Live 24 Dec: **PASS**

### Case 13 — Payment TIMEOUT

New setup, reserve, checkout with `X-Payment-Outcome: TIMEOUT`. Wait about 8–15 seconds. Poll order. Then catalog.

Pass: order `CANCELLED`, stock restored.  
Live 24 Dec: **PASS**

### Case 14 — Bad webhook signature

```http
POST /api/payments/webhook
Content-Type: application/json
X-Signature: t=1,v1=deadbeef

{
  "event_id": "evt-bad",
  "payment_id": "pay-bad",
  "order_id": "ord-bad",
  "reservation_id": "res-bad",
  "status": "SUCCEEDED"
}
```

Pass: `401`. Stock unchanged.  
Live 24 Dec: **PASS**

### Case 15 — Duplicate webhook

After a `CONFIRMED` order, send a correctly signed webhook twice with the same `event_id`. Secret: `whsec_aiopen_r2_test`.

Pass: both `200`, order stays `CONFIRMED`.  
Live 24 Dec: **PASS**

This HMAC is easier in a script than in Postman. Automated tests and the live run already covered it. For a screenshot, Case 14 is enough unless they ask for a signed webhook.

### Case 16 — Concurrent hammer, oversell 0

Setup `stock: 10`, `users: 20`. Fire 20 reserves at the same time.

Pass: exactly 10 × `200`, 10 × `409`. Catalog `available: 0`, `reserved: 10`, confirmed not above seed.  
Live 24 Dec: **PASS** — 10 reserved, 10 sold out, catalog `available 0 / reserved 10 / confirmed 0`.

### Case 17 — Waiting room

```http
POST /api/eval/config
Content-Type: application/json

{ "reserve_max_inflight": 1 }
```

Setup stock 20, users 8 or more. Fire reserves in parallel.

Pass: some `200`, some `429`, header `Retry-After: 1`, body `waiting_room: true` and `position`.

Then restore:

```http
POST /api/eval/config
Content-Type: application/json

{ "reserve_max_inflight": 200 }
```

Live 24 Dec: **PASS** — 2 × `200`, 18 × `429 WAITING_ROOM`. Cap restored to 200.

Postman Runner is often too slow. Use a parallel script. Sequential Postman clicks will all get `200`.

### Case 18 — Per-user rate limit

Setup stock 80, users 1. Same user sends more than 30 reserves in one second.

Pass: some `429` with `RATE_LIMITED` and `Retry-After: 1`.  
Live 24 Dec: **PASS** with k6, 40 parallel reserves from one user, 10 × `429 RATE_LIMITED`.

### Case 19 — Reservation TTL

Setup, reserve, do **not** checkout. Wait 120+ seconds. Then checkout that `reservation_id`.

Pass: checkout `409`, catalog stock restored.  
Live 24 Dec: **PASS** after 125 seconds.

### Case 20 — k6 load test

```powershell
docker run --rm -i -v ${PWD}/loadtest:/scripts -e BASE_URL=https://8-231-122-220.nip.io -e STOCK=20 -e VUS=30 grafana/k6 run /scripts/flash.js
```

Pass: reserve `200` = 20, sold out `409` = 10, confirmed = 20, oversell `0`.  
Live 24 Dec: **PASS**

| Metric | 24 Dec live |
|---|---|
| HTTP requests | 194 |
| Requests / sec | 15.00 |
| HTTP p95 | 3.54 s |
| HTTP error rate | 0.00% |
| Reserve `200` | 20 |
| Sold out `409` | 10 |
| Orders `CONFIRMED` | 20 |
| Oversell | **0** |

Older report is in [`loadtest/REPORT.md`](loadtest/REPORT.md).

### Case 21 — Automated script

```powershell
powershell -File tests/run.ps1
```

Pass: 12/12.  
Live 24 Dec: **PASS** 12/12.

---

## 7. Screenshot checklist

Take these. One screenshot per case is enough if status and body are visible.

1. Browser health `UP`
2. Setup `200` with tokens
3. Catalog after setup
4. Reserve `401` without token
5. Reserve `200` with `reservation_id`
6. Catalog available after reserve
7. Second reserve `409 SOLD_OUT`
8. Checkout `400` without key
9. Checkout `200`
10. Order `CONFIRMED`
11. Same idempotency key, same order id
12. Order `FAILED` + catalog stock back
13. Order `CANCELLED` + catalog stock back
14. Webhook `401` bad signature
15. Hammer: 10 success / 10 sold out, or k6 summary with oversell 0
16. Waiting room `429` with `waiting_room` and `Retry-After`
17. Rate limit `429 RATE_LIMITED`
18. TTL checkout `409`
19. `tests/run.ps1` Passed 12 Failed 0
20. GitHub repo public page
21. Incognito health `UP`

---

## 8. What is not on the public Gateway

| Item | Where it lives |
|---|---|
| Catalog replay `POST /api/eval/replay` | Catalog port `8083`, not public |
| Internal confirm / release / payment create | Ports `8081` / `8085`, `X-Internal-Key` |
| MySQL and Redis | Inside the VM only |

Replay is implemented. It is not a public URL. `POST /api/eval/replay` on Gateway returns `404`.

M7 observability, chaos, and DLQ are not in this deploy. Do not claim them in the walkthrough.

---

## 9. Files to open if they ask

| Question | File |
|---|---|
| How to run | `README.md` |
| Diagram, data model, trade-offs | `ARCHITECTURE.md` |
| Why this design | `DESIGN.md` |
| API shapes | `docs/openapi.yaml` |
| Event payloads | `docs/events.md` |
| Tables | `db/schema.sql` |
| Stock SQL | Inventory service |
| Saga / webhook | Checkout service |
| Read model | Catalog service |
| Load numbers | `loadtest/REPORT.md` |
