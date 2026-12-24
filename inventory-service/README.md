# Inventory Service

This file is for anyone new to the project. It explains what Inventory does, why it exists, and how stock moves from setup to reserve to confirm or release.

## In one line

**Inventory is the stock source of truth.** It runs on port `8081`. It decides how many units are available, reserved, or sold. The Gateway only forwards the request here. Inventory keeps the real stock count in MySQL.

## Why it exists

A flash sale fails when two people buy the last unit. Inventory stops that.

- Stock lives in one place, so every reserve sees the same count.
- A reserve succeeds only when enough units are still available.
- A reservation holds stock for a short time, then releases it if checkout does not finish.
- Payment success confirms the sale. Payment failure puts the stock back.

The rule that must always stay true:

```text
seed_stock = available + reserved + confirmed_qty
```

## Diagram — inventory flow

![Inventory Flow Blinkut](docs/inventory-flow.jpg)

The client calls the Gateway. The Gateway forwards setup and reserve to Inventory. Checkout later asks Inventory to confirm or release. Inventory writes each stock change to the outbox, and the publisher sends that event to Redis.

One detail the diagram shortens: Inventory writes an outbox event right after reserve as well, not only after confirm or release. Setup also writes an `inventory.seeded` event.

## What Inventory stores

Inventory uses the MySQL database `inventory`. These tables must already exist. The service does not create them on startup. The schema is in `db/schema.sql`.

| Table | Job |
|---|---|
| `inventory` | Stock for one store and one product |
| `reservations` | Which user holds how many units, and when the hold expires |
| `outbox` | Stock-change events waiting to be published |

Stock columns:

| Column | Meaning |
|---|---|
| `available` | Units a new user can still reserve |
| `reserved` | Units held by open reservations |
| `confirmed_qty` | Units already sold |
| `seed_stock` | Units that were loaded at setup |
| `version` | Counter that increases on every stock change |

Example, starting stock 3:

| Action | available | reserved | confirmed_qty |
|---|---|---|---|
| Setup | 3 | 0 | 0 |
| Reserve 1 | 2 | 1 | 0 |
| Payment success, confirm | 2 | 0 | 1 |
| Payment fail, release | 3 | 0 | 0 |

## APIs

Public APIs go through the Gateway. Live: `https://8-231-122-220.nip.io`. Local: `http://localhost:8080`.

| API | Who calls it | What it does |
|---|---|---|
| `POST /api/eval/setup` | Test script | Loads stock and creates user tokens |
| `POST /api/cart/reserve` | App | Holds stock and returns `reservation_id` |

Internal APIs stay off the Gateway. Checkout calls Inventory directly on port `8081`. On the live VM those internal ports are not public, so test them only from inside the machine or on a local run.

| API | What it does |
|---|---|
| `GET /internal/reservations/{id}` | Reads one reservation |
| `POST /internal/reservations/{id}/confirm` | Marks the sale complete |
| `POST /internal/reservations/{id}/release` | Puts reserved stock back |

Internal calls need the header `X-Internal-Key`.

## Step 1 — setup

Tests start by loading stock:

```http
POST https://8-231-122-220.nip.io/api/eval/setup
Content-Type: application/json

{
  "store_id": "s3",
  "product_id": "p3",
  "stock": 3,
  "users": 2
}
```

Inventory then:

- sets `s3` + `p3` stock to 3
- clears old reservations for that product
- creates 2 users and stores their tokens in Redis
- returns the user ids and tokens

This endpoint works only when eval is enabled. Local default is on.

## Step 2 — reserve

The user adds an item to the cart:

```http
POST https://8-231-122-220.nip.io/api/cart/reserve
Authorization: Bearer <token>
Content-Type: application/json

{
  "store_id": "s3",
  "product_id": "p3",
  "qty": 1
}
```

Inventory does this in order:

1. Checks the bearer token in Redis. A missing or bad token returns `401`.
2. Checks the rate limit. Too many reserve calls from one user return `429` and `Retry-After`.
3. Checks the waiting room. If too many reserves for this product are already in flight, the user is queued and the response is `429`, `Retry-After: 1`, `waiting_room: true`, and `position`.
4. Runs one atomic update:

```sql
UPDATE inventory
SET available = available - 1,
    reserved = reserved + 1,
    version = version + 1
WHERE store_id = 's3'
  AND product_id = 'p3'
  AND available >= 1
```

5. If the update changes the row, Inventory creates a reservation with status `RESERVED` and a 120 second expiry.
6. The response is `{ "reservation_id": "..." }`.
7. If no row changes, the product is sold out and the response is `409`.

This is the zero-oversell step. If stock is 3 and 20 users reserve at the same time, exactly 3 reserves succeed. The other 17 get `409`.

## Step 3 — confirm or release

Checkout uses the `reservation_id`.

Payment success:

```http
POST http://localhost:8081/internal/reservations/{id}/confirm
X-Internal-Key: <internal-key>
```

- reservation becomes `CONFIRMED`
- `reserved` goes down
- `confirmed_qty` goes up

Payment fail, timeout, or expiry:

```http
POST http://localhost:8081/internal/reservations/{id}/release
X-Internal-Key: <internal-key>
Content-Type: application/json

{
  "reason": "PAYMENT_FAILED"
}
```

- reservation becomes `RELEASED` or `EXPIRED`
- `reserved` goes down
- `available` goes back up

A reservation can be confirmed or released only while its status is `RESERVED`. A second confirm or release returns `409`.

## Step 4 — reservation TTL

If the user reserves and does not finish checkout, the hold must not last forever. `ReservationExpiryJob` runs every 2 seconds, finds expired `RESERVED` rows, and releases that stock. Default TTL is 120 seconds.

## Step 5 — outbox and Redis

Every stock change is written to the `outbox` table in the same database transaction as the stock update. The event starts as `PENDING`.

`OutboxPublisher` runs every 500 ms, sends pending events to the Redis stream `blinkut.events`, and marks them `PUBLISHED`.

Catalog reads these events and updates the product view. Inventory does not call Catalog.

Event names:

| Event | When |
|---|---|
| `inventory.seeded` | Setup loads stock |
| `inventory.reserved` | Reserve succeeds |
| `inventory.confirmed` | Payment success confirms the hold |
| `inventory.released` | Release or expiry puts stock back |

## What Inventory does, and what other services do

| Job | Who does it |
|---|---|
| Keep the real stock count | Inventory |
| Reserve, confirm, release, expire | Inventory |
| Check the user token on reserve | Inventory |
| Forward `/api/cart/reserve` and `/api/eval/setup` | Gateway |
| Create the order and call confirm or release | Checkout |
| Show products and stock to the app | Catalog |

## application.properties

`src/main/resources/application.properties` holds Inventory settings. Spring reads this file when the service starts.

A second file, `application-local.properties`, loads only when the `local` profile is active. That file holds the local MySQL password and is not committed to git.

### Profile `local`

A profile is a settings mode. `local` means the service is running on this machine.

| File | When it loads |
|---|---|
| `application.properties` | Always |
| `application-local.properties` | Only when profile is `local` |

`application.properties` leaves the password empty:

```properties
spring.datasource.password=${MYSQL_PASSWORD:}
```

`${MYSQL_PASSWORD:}` means: use the `MYSQL_PASSWORD` environment variable if it is set, otherwise use an empty password.

The real local password is in `application-local.properties`. Without the `local` profile, Spring never reads that file, MySQL sees no password, and startup fails with:

```text
Access denied for user 'root'@'localhost' (using password: NO)
```

Start Inventory with the local profile:

```text
--spring.profiles.active=local
```

A correct start logs:

```text
The following 1 profile is active: "local"
```

### Port and name

```properties
server.port=8081
spring.application.name=inventory-service
```

- `server.port=8081` — Inventory listens on `http://localhost:8081`. The Gateway forwards reserve and setup calls to this port.
- `spring.application.name` — logs show the service name `inventory-service`.

### MySQL

```properties
spring.datasource.url=jdbc:mysql://localhost:3306/inventory?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC
spring.datasource.username=${MYSQL_USER:root}
spring.datasource.password=${MYSQL_PASSWORD:}
```

Inventory connects to the MySQL database `inventory`.

| Part | Meaning |
|---|---|
| `localhost:3306` | MySQL is on this machine |
| `/inventory` | Database name |
| `useSSL=false` | SSL is off for local MySQL |
| `allowPublicKeyRetrieval=true` | Needed for local MySQL 8 login |
| `serverTimezone=UTC` | JDBC timezone |
| `${MYSQL_USER:root}` | Use `MYSQL_USER` if set, otherwise `root` |

### Redis

```properties
spring.data.redis.host=localhost
spring.data.redis.port=6379
```

Redis is on this machine at port `6379`. Inventory uses Redis to:

- check user tokens
- count reserve rate limits
- publish outbox events to `blinkut.events`

### JPA

```properties
spring.jpa.hibernate.ddl-auto=none
spring.jpa.open-in-view=false
spring.jpa.properties.hibernate.jdbc.time_zone=Asia/Kolkata
```

- `ddl-auto=none` — Hibernate does not create, change, or drop tables. The tables must already exist in MySQL. This setting does not block inserts or updates. A POST request can still save stock and reservations. Restarting the service does not delete that data.
- `open-in-view=false` — the database connection is not kept open after the request finishes.
- `hibernate.jdbc.time_zone=Asia/Kolkata` — reservation expiry uses India time, so a hold does not expire immediately because of a UTC mismatch.

### Blinkut settings

```properties
blinkut.eval-enabled=${EVAL_ENDPOINTS_ENABLED:true}
blinkut.reservation-ttl-seconds=${RESERVATION_TTL_SECONDS:120}
blinkut.reserve-max-per-second=${RESERVE_MAX_PER_SECOND:30}
blinkut.reserve-max-inflight=${RESERVE_MAX_INFLIGHT:200}
blinkut.internal-api-key=${INTERNAL_API_KEY:dev-internal-key}
```

These are project settings. `BlinkutProperties` reads them. `${NAME:default}` means: use the environment variable if it is set, otherwise use the default.

| Setting | Default | Job |
|---|---|---|
| `blinkut.eval-enabled` | `true` | Turns `POST /api/eval/setup` on or off |
| `blinkut.reservation-ttl-seconds` | `120` | Holds reserved stock for 120 seconds |
| `blinkut.reserve-max-per-second` | `30` | One user can send at most 30 reserve calls per second |
| `blinkut.reserve-max-inflight` | `200` | Max reserves in flight for one store + product |
| `blinkut.internal-api-key` | `dev-internal-key` | Key for Checkout confirm and release calls |

`blinkut.eval-enabled`

- `true` — setup works. Tests can load stock and create user tokens.
- `false` — setup returns `404`. Nobody can reset stock from outside.

Local tests keep this `true`. A real production setup should turn it off.

`blinkut.reservation-ttl-seconds`

After a successful reserve, stock stays held for 120 seconds. If checkout does not finish in that time, Inventory marks the reservation `EXPIRED` and puts the stock back to `available`. A user cannot lock stock forever by leaving an item in the cart.

`blinkut.reserve-max-per-second`

Inventory stores a Redis count per user per second:

```text
ratelimit:reserve:<userId>:<currentSecond>
```

Calls 1 to 30 in the same second are allowed. The 31st call returns `429` and `Retry-After: 1`. The limit is per user, not for the whole service.

`blinkut.internal-api-key`

This is a service-to-service key, not a public API key. Checkout calls Inventory directly:

```http
POST /internal/reservations/{id}/confirm
POST /internal/reservations/{id}/release
GET  /internal/reservations/{id}
```

Each call must send:

```http
X-Internal-Key: dev-internal-key
```

A missing or wrong key returns `401`. Checkout and Inventory must use the same key, or confirm and release will fail.

### Health

```properties
management.endpoints.web.exposure.include=health
```

Only the health endpoint is exposed:

```text
http://localhost:8081/actuator/health
```

## Code map

```text
inventory-service/
  src/main/java/com/blinkut/inventory/
    InventoryApplication.java
    controller/EvalController.java
    controller/CartController.java
    controller/InternalReservationController.java
    config/AuthFilter.java
    service/impl/InventoryServiceImpl.java
    repository/InventoryStockRepository.java
    scheduler/ReservationExpiryJob.java
    scheduler/OutboxPublisher.java
  src/main/resources/application.properties
  src/main/resources/application-local.properties
  docs/inventory-flow.jpg
```

| File | What to read it for |
|---|---|
| `EvalController` | Setup API |
| `CartController` | Reserve API |
| `AuthFilter` | Bearer token and internal key |
| `InventoryServiceImpl` | Setup, reserve, confirm, release, expire |
| `InventoryStockRepository` | Atomic stock updates |
| `ReservationExpiryJob` | TTL release |
| `OutboxPublisher` | Redis event publish |
| `application.properties` | Port, MySQL, Redis, JPA, Blinkut settings |
| `application-local.properties` | Local MySQL password, loaded only with profile `local` |

## How to run it

MySQL and Redis must already be running. The `inventory` database tables must already exist. Then:

```powershell
cd C:\Code\blinkut-flash-sale\inventory-service
mvn spring-boot:run "-Dspring-boot.run.profiles=local"
```

Inventory is ready when it is listening on port `8081`. Public calls still go to the Gateway on port `8080`. Local test: `http://localhost:8080`. Live test: `https://8-231-122-220.nip.io`.
