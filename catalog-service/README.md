# Catalog Service

This file is for anyone new to the project. It explains what Catalog does, why it exists, and how store products stay in sync with Inventory.

## In one line

**Catalog is the store product read model.** It runs on port `8083`. It shows products and stock to the app. It does not reserve, confirm, or release stock. Inventory remains the stock source of truth.

## Why it exists

A flash sale page is read far more often than it is bought. Catalog keeps a copy of product stock so the store page does not hit Inventory on every refresh.

- Catalog stores one row per store and product in `product_view`.
- Inventory publishes stock-change events to Redis. Catalog consumes those events.
- A short Redis cache makes repeated product reads cheap.
- If the view is wrong or empty, replay rebuilds it from the event stream.

Catalog never calls Inventory over HTTP.

## Diagram — catalog flow

![Catalog Flow Blinkut](docs/catalog-flow.png)

Inventory writes stock events to Redis stream `blinkut.events`. Catalog reads `inventory.*` events, updates `product_view`, and deletes the cache key. The app then calls the Gateway, and the Gateway forwards `GET /api/stores/{storeId}/products` to Catalog.

## What Catalog stores

Catalog uses the MySQL database `catalog`. These tables must already exist. The service does not create them on startup. The schema is in `db/schema.sql`.

| Table | Job |
|---|---|
| `product_view` | Product name and stock copy for one store and one product |
| `processed_events` | Event ids Catalog has already applied |

`product_view` columns:

| Column | Meaning |
|---|---|
| `available` | Units a new user can still reserve |
| `reserved` | Units held by open reservations |
| `confirmed_qty` | Units already sold |
| `sequence_no` | Last applied event sequence for this product |
| `updated_at` | When Catalog last applied an event |

Catalog also uses Redis:

| Key | Job |
|---|---|
| `blinkut.events` | Stream of Inventory and Checkout events |
| `catalog:{storeId}` | Cached product list, TTL 15 seconds |
| `auth:token:{token}` | User token lookup |

## APIs

Public API goes through the Gateway. Live: `https://8-231-122-220.nip.io`. Local: `http://localhost:8080`.

| API | Who calls it | What it does |
|---|---|---|
| `GET /api/stores/{storeId}/products` | App | Returns products and stock for one store |

This call needs a Bearer token.

Eval API stays off the Gateway. Call Catalog directly on port `8083`. On the live VM port `8083` is not public.

| API | What it does |
|---|---|
| `POST /api/eval/replay` | Clears the view and rebuilds it from the Redis stream |

Replay does not need a Bearer token. It works only when eval is enabled.

## Step 1 — consume Inventory events

`CatalogEventConsumer` runs every 400 ms. It reads new records from `blinkut.events` using consumer group `catalog`.

For each event Catalog:

1. Ignores anything that is not `inventory.*`.
2. Skips an `event_id` that is already in `processed_events`.
3. Skips an event whose `sequence_no` is not newer than the current `product_view` row.
4. Writes the snapshot: `available`, `reserved`, `confirmed_qty`.
5. Sets the product name to `Flash {productId}`.
6. Deletes Redis key `catalog:{storeId}`.

Event names Catalog applies:

| Event | When |
|---|---|
| `inventory.seeded` | Setup loads stock |
| `inventory.reserved` | Reserve succeeds |
| `inventory.confirmed` | Payment success confirms the hold |
| `inventory.released` | Release or expiry puts stock back |

The payload is a full stock snapshot, not a plus/minus change. That is why Catalog can apply the latest sequence and ignore older ones.

## Step 2 — get store products

```http
GET https://8-231-122-220.nip.io/api/stores/s1/products
Authorization: Bearer <token>
```

Catalog does this in order:

1. Checks the bearer token in Redis. A missing token returns `401 Bearer token required`. A bad token returns `401 Token is invalid`.
2. Looks up Redis key `catalog:s1`.
3. If the cache hits, returns that JSON.
4. If the cache misses, reads `product_view` for that store, stores the JSON in Redis for 15 seconds, and returns it.

Example response shape:

```json
{
  "store_id": "s1",
  "products": [
    {
      "product_id": "p1",
      "name": "Flash p1",
      "available": 2,
      "reserved": 0,
      "confirmed_qty": 1,
      "updated_at": "2026-12-22T15:23:05.119"
    }
  ]
}
```

After a successful checkout, Catalog `available` and `confirmed_qty` should match Inventory.

## Step 3 — replay

```http
POST http://localhost:8083/api/eval/replay
```

Replay:

1. Deletes all `product_view` rows.
2. Deletes all `processed_events` rows.
3. Reads `blinkut.events` from the start.
4. Applies every `inventory.*` event again in stream order.

Success response:

```json
{ "status": "replayed" }
```

Use replay when the Catalog view is empty or out of date, then call get-products again.

## What Catalog does, and what other services do

| Job | Who does it |
|---|---|
| Keep the real stock count | Inventory |
| Publish stock events | Inventory |
| Keep the product read model | Catalog |
| Show products to the app | Catalog |
| Forward `/api/stores/**` | Gateway |
| Create orders | Checkout |

## application.properties

`src/main/resources/application.properties` holds Catalog settings. Spring reads this file when the service starts.

A second file, `application-local.properties`, loads only when the `local` profile is active. That file holds the local MySQL password.

### Profile `local`

| File | When it loads |
|---|---|
| `application.properties` | Always |
| `application-local.properties` | Only when profile is `local` |

Start Catalog with the local profile:

```text
--spring.profiles.active=local
```

### Port and name

```properties
server.port=8083
spring.application.name=catalog-service
```

### MySQL

```properties
spring.datasource.url=jdbc:mysql://localhost:3306/catalog?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC
spring.datasource.username=${MYSQL_USER:root}
spring.datasource.password=${MYSQL_PASSWORD:}
```

Catalog connects to the MySQL database `catalog`.

### Redis

```properties
spring.data.redis.host=localhost
spring.data.redis.port=6379
```

Catalog uses Redis to:

- check user tokens
- read Inventory events from `blinkut.events`
- cache store products under `catalog:{storeId}`

### JPA

```properties
spring.jpa.hibernate.ddl-auto=none
spring.jpa.open-in-view=false
spring.jpa.properties.hibernate.jdbc.time_zone=Asia/Kolkata
```

- `ddl-auto=none` — Hibernate does not create or change tables. Tables must already exist.
- `open-in-view=false` — the database connection is not kept open after the request finishes.

### Blinkut settings

```properties
blinkut.eval-enabled=${EVAL_ENDPOINTS_ENABLED:true}
```

| Setting | Default | Job |
|---|---|---|
| `blinkut.eval-enabled` | `true` | Turns `POST /api/eval/replay` on or off |

- `true` — replay works.
- `false` — replay returns `404`.

### Health

```properties
management.endpoints.web.exposure.include=health
```

```text
http://localhost:8083/actuator/health
```

## Code map

```text
catalog-service/
  src/main/java/com/blinkut/catalog/
    CatalogApplication.java
    controller/CatalogController.java
    config/AuthFilter.java
    consumer/CatalogEventConsumer.java
    service/impl/CatalogServiceImpl.java
    repository/ProductViewRepository.java
    repository/ProcessedEventRepository.java
  src/main/resources/application.properties
  src/main/resources/application-local.properties
  docs/catalog-flow.png
```

| File | What to read it for |
|---|---|
| `CatalogController` | Get-products and replay APIs |
| `AuthFilter` | Bearer token check |
| `CatalogEventConsumer` | Redis stream poll |
| `CatalogServiceImpl` | Cache, apply event, replay |
| `application.properties` | Port, MySQL, Redis, eval flag |

## How to run it

MySQL and Redis must already be running. Inventory should also be running if you want live stock events. The `catalog` database tables must already exist. Then:

```powershell
cd C:\Code\blinkut-flash-sale\catalog-service
mvn spring-boot:run "-Dspring-boot.run.profiles=local"
```

Catalog is ready when it is listening on port `8083`. Public product reads still go to the Gateway. Local: `http://localhost:8080`. Live: `https://8-231-122-220.nip.io`.
