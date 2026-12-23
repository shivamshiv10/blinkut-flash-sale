# Event schemas

This file documents the events the running services actually publish. Field names match the Java outbox writers, not the earlier design notes.

Redis stream: `blinkut.events`  
Stream field: `data` = the full event JSON

MySQL is the source of truth. Inventory and Checkout write the business row and an outbox row in the same database transaction. A publisher then `XADD`s the outbox payload to Redis.

HTTP contracts: [`openapi.yaml`](openapi.yaml)

## Envelope

Every event uses this envelope:

```json
{
  "event_id": "3f2a9c1e-1111-2222-3333-444444444444",
  "event_type": "inventory.reserved",
  "occurred_at": "2026-12-23T10:00:00.123Z",
  "aggregate_id": "s1:p1",
  "sequence_no": 4,
  "payload": {}
}
```

| Field | Type | Meaning |
|---|---|---|
| `event_id` | string UUID | Unique id. Consumers skip a duplicate |
| `event_type` | string | Event name |
| `occurred_at` | string | `Instant.now()` ISO-8601 |
| `aggregate_id` | string | `{store_id}:{product_id}` |
| `sequence_no` | number | Inventory: stock `version`. Checkout: epoch millis |
| `payload` | object | Event body |
| `reservation_id` | string | Present on Inventory reserve / confirm / release events, also copied at the top level |

There is no `correlation_id` on the published event today.

## Publishers and consumers

| Event | Publisher | Consumer | When |
|---|---|---|---|
| `inventory.seeded` | Inventory | Catalog | `POST /api/eval/setup` |
| `inventory.reserved` | Inventory | Catalog | `POST /api/cart/reserve` succeeds |
| `inventory.confirmed` | Inventory | Catalog | Payment success confirm |
| `inventory.released` | Inventory | Catalog | Payment fail, timeout, or reservation TTL |
| `order.pending` | Checkout | Notification | Checkout creates the order |
| `order.confirmed` | Checkout | Notification | Webhook `SUCCEEDED` |
| `order.failed` | Checkout | Notification | Webhook `FAILED` |
| `order.cancelled` | Checkout | Notification | Payment timeout cancel |

Catalog ignores `order.*`. Notification ignores `inventory.*`.

Catalog applies a stock snapshot only when `sequence_no` is greater than the last sequence for that store + product. Duplicate `event_id`s are skipped. Replay clears `product_view` and `processed_events`, then reads `blinkut.events` from the start.

## Inventory payload base

Every Inventory event payload starts with the stock snapshot after the change:

```json
{
  "store_id": "s1",
  "product_id": "p1",
  "available": 4,
  "reserved": 1,
  "confirmed_qty": 0,
  "seed_stock": 5,
  "version": 4
}
```

| Field | Type | Meaning |
|---|---|---|
| `store_id` | string | Store |
| `product_id` | string | Product |
| `available` | int | Units a new reserve can still take |
| `reserved` | int | Units held by open reservations |
| `confirmed_qty` | int | Units already sold |
| `seed_stock` | int | Units loaded at setup |
| `version` | long | Increases on every stock change. Same value as envelope `sequence_no` |

Invariant: `seed_stock = available + reserved + confirmed_qty`.

## `inventory.seeded`

Setup loads stock. Payload is the base snapshot only.

```json
{
  "event_id": "a1111111-1111-1111-1111-111111111111",
  "event_type": "inventory.seeded",
  "occurred_at": "2026-12-23T10:00:00.000Z",
  "aggregate_id": "s1:p1",
  "sequence_no": 1,
  "payload": {
    "store_id": "s1",
    "product_id": "p1",
    "available": 5,
    "reserved": 0,
    "confirmed_qty": 0,
    "seed_stock": 5,
    "version": 1
  }
}
```

## `inventory.reserved`

Reserve succeeds. Extra payload fields: `reservation_id`, `user_id`, `qty`, `ttl_seconds`.

```json
{
  "event_id": "b2222222-2222-2222-2222-222222222222",
  "event_type": "inventory.reserved",
  "occurred_at": "2026-12-23T10:00:01.000Z",
  "aggregate_id": "s1:p1",
  "sequence_no": 2,
  "reservation_id": "fd10d921-cff5-4616-91b5-0f0684ead166",
  "payload": {
    "store_id": "s1",
    "product_id": "p1",
    "available": 4,
    "reserved": 1,
    "confirmed_qty": 0,
    "seed_stock": 5,
    "version": 2,
    "reservation_id": "fd10d921-cff5-4616-91b5-0f0684ead166",
    "user_id": "u_70772579",
    "qty": 1,
    "ttl_seconds": 120
  }
}
```

## `inventory.confirmed`

Payment success. Extra payload fields: `reservation_id`, `qty`, `reason` = `CONFIRMED`.

```json
{
  "event_id": "c3333333-3333-3333-3333-333333333333",
  "event_type": "inventory.confirmed",
  "occurred_at": "2026-12-23T10:00:03.000Z",
  "aggregate_id": "s1:p1",
  "sequence_no": 3,
  "reservation_id": "fd10d921-cff5-4616-91b5-0f0684ead166",
  "payload": {
    "store_id": "s1",
    "product_id": "p1",
    "available": 4,
    "reserved": 0,
    "confirmed_qty": 1,
    "seed_stock": 5,
    "version": 3,
    "reservation_id": "fd10d921-cff5-4616-91b5-0f0684ead166",
    "qty": 1,
    "reason": "CONFIRMED"
  }
}
```

## `inventory.released`

Stock goes back to `available`. Extra payload fields: `reservation_id`, `qty`, `reason`.

`reason` values used by the running code:

| Reason | When |
|---|---|
| `PAYMENT_FAILED` | Webhook `FAILED` |
| `PAYMENT_TIMEOUT` | Checkout timeout cancel |
| `EXPIRED` | Reservation TTL |
| `RELEASED` | Release call with no reason |

```json
{
  "event_id": "d4444444-4444-4444-4444-444444444444",
  "event_type": "inventory.released",
  "occurred_at": "2026-12-23T10:02:01.000Z",
  "aggregate_id": "s1:p1",
  "sequence_no": 3,
  "reservation_id": "fd10d921-cff5-4616-91b5-0f0684ead166",
  "payload": {
    "store_id": "s1",
    "product_id": "p1",
    "available": 5,
    "reserved": 0,
    "confirmed_qty": 0,
    "seed_stock": 5,
    "version": 3,
    "reservation_id": "fd10d921-cff5-4616-91b5-0f0684ead166",
    "qty": 1,
    "reason": "EXPIRED"
  }
}
```

## Order payload base

Every Checkout event payload is the order snapshot:

```json
{
  "order_id": "af1e09d6-108a-4957-83e6-9c9d6a35e852",
  "reservation_id": "fd10d921-cff5-4616-91b5-0f0684ead166",
  "store_id": "s1",
  "product_id": "p1",
  "user_id": "u_70772579",
  "qty": 1,
  "status": "PENDING_PAYMENT"
}
```

| Field | Type | Meaning |
|---|---|---|
| `order_id` | string | Order id |
| `reservation_id` | string | Inventory hold |
| `store_id` | string | Store |
| `product_id` | string | Product |
| `user_id` | string | Customer |
| `qty` | int | Units |
| `status` | string | `PENDING_PAYMENT`, `CONFIRMED`, `FAILED`, or `CANCELLED` |

Checkout `sequence_no` is `Instant.now().toEpochMilli()`, not the Inventory stock version.

## `order.pending`

```json
{
  "event_id": "e5555555-5555-5555-5555-555555555555",
  "event_type": "order.pending",
  "occurred_at": "2026-12-23T10:00:02.000Z",
  "aggregate_id": "s1:p1",
  "sequence_no": 1766480002000,
  "payload": {
    "order_id": "af1e09d6-108a-4957-83e6-9c9d6a35e852",
    "reservation_id": "fd10d921-cff5-4616-91b5-0f0684ead166",
    "store_id": "s1",
    "product_id": "p1",
    "user_id": "u_70772579",
    "qty": 1,
    "status": "PENDING_PAYMENT"
  }
}
```

## `order.confirmed`

Same payload shape. `status` is `CONFIRMED`.

```json
{
  "event_id": "f6666666-6666-6666-6666-666666666666",
  "event_type": "order.confirmed",
  "occurred_at": "2026-12-23T10:00:03.000Z",
  "aggregate_id": "s1:p1",
  "sequence_no": 1766480003000,
  "payload": {
    "order_id": "af1e09d6-108a-4957-83e6-9c9d6a35e852",
    "reservation_id": "fd10d921-cff5-4616-91b5-0f0684ead166",
    "store_id": "s1",
    "product_id": "p1",
    "user_id": "u_70772579",
    "qty": 1,
    "status": "CONFIRMED"
  }
}
```

## `order.failed`

Same payload shape. `status` is `FAILED`.

```json
{
  "event_id": "a7777777-7777-7777-7777-777777777777",
  "event_type": "order.failed",
  "occurred_at": "2026-12-23T10:00:03.000Z",
  "aggregate_id": "s1:p1",
  "sequence_no": 1766480003000,
  "payload": {
    "order_id": "af1e09d6-108a-4957-83e6-9c9d6a35e852",
    "reservation_id": "fd10d921-cff5-4616-91b5-0f0684ead166",
    "store_id": "s1",
    "product_id": "p1",
    "user_id": "u_70772579",
    "qty": 1,
    "status": "FAILED"
  }
}
```

## `order.cancelled`

Same payload shape. `status` is `CANCELLED`. Written when payment times out.

```json
{
  "event_id": "b8888888-8888-8888-8888-888888888888",
  "event_type": "order.cancelled",
  "occurred_at": "2026-12-23T10:00:10.000Z",
  "aggregate_id": "s1:p1",
  "sequence_no": 1766480010000,
  "payload": {
    "order_id": "af1e09d6-108a-4957-83e6-9c9d6a35e852",
    "reservation_id": "fd10d921-cff5-4616-91b5-0f0684ead166",
    "store_id": "s1",
    "product_id": "p1",
    "user_id": "u_70772579",
    "qty": 1,
    "status": "CANCELLED"
  }
}
```

## Payment webhook body

This is an HTTP callback, not a Redis event. Payment mock posts it to Checkout.

```json
{
  "event_id": "evt-uuid",
  "payment_id": "pay-uuid",
  "order_id": "af1e09d6-108a-4957-83e6-9c9d6a35e852",
  "reservation_id": "fd10d921-cff5-4616-91b5-0f0684ead166",
  "status": "SUCCEEDED"
}
```

`status` is `SUCCEEDED` or `FAILED`. Header:

```text
X-Signature: t=<unix seconds>,v1=<hex HMAC-SHA256(secret, "<t>.<raw body>")>
```
