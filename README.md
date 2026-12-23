# Blinkut Flash Sale

Blinkut Flash Sale is a backend for a festival drop. Users reserve limited stock, check out, and pay. The system must not sell more units than exist, must not create two orders for the same checkout key, and must show catalog stock within seconds of a reserve, confirm, or release.

Live public API: `http://8.231.122.220:8080`  
Local public API: `http://localhost:8080`

Health: [`http://8.231.122.220:8080/actuator/health`](http://8.231.122.220:8080/actuator/health) should return `{"status":"UP"}`.

Architecture, data model, and trade-offs: [`ARCHITECTURE.md`](ARCHITECTURE.md)

Original design notes: [`DESIGN.md`](DESIGN.md)

OpenAPI: [`docs/openapi.yaml`](docs/openapi.yaml)  
Event schemas: [`docs/events.md`](docs/events.md)

## What it does

1. Test setup loads stock and creates user tokens.
2. A user reserves stock and gets a `reservation_id`.
3. Checkout turns that reservation into an order and starts payment.
4. Payment success confirms the sale. Payment fail or timeout puts the stock back.
5. Catalog shows store products from a read model, not by calling Inventory on every page load.
6. Notification stores an order result row after checkout events.

## Services

| Folder | Port | Job |
|---|---|---|
| `gateway` | 8080 | Public entry. Routes requests |
| `inventory-service` | 8081 | Stock, reserve, confirm, release |
| `checkout-service` | 8082 | Orders, idempotency, webhook |
| `catalog-service` | 8083 | Store product read model |
| `notification-worker` | 8084 | Order notification rows |
| `payment-mock` | 8085 | Fake payment + signed webhook |

Service notes:

- [Gateway](gateway/README.md)
- [Inventory](inventory-service/README.md)
- [Checkout](checkout-service/README.md)
- [Catalog](catalog-service/README.md)
- [Notification](notification-worker/README.md)
- [Payment mock](payment-mock/README.md)

## Prerequisites

- Java 17
- Maven 3.9+
- MySQL 8
- Redis 7

This repo does not create tables on startup. Hibernate `ddl-auto` is `none`. Create the schema first.

## Docker Compose

This is the path for a live server. Compose starts its own MySQL and Redis. It does not use the MySQL on your laptop.

```powershell
copy .env.example .env
```

Edit `.env` and set `MYSQL_PASSWORD`. Then start Compose. Each service Dockerfile builds its own jar:

```powershell
docker compose up -d --build
```

Local Compose public API: `http://localhost:8080`

The current live deploy is on a Google Cloud VM:

```text
http://8.231.122.220:8080
```

Only port `8080` is public. Ports `8081`–`8085`, MySQL, and Redis stay inside the VM. Keep that VM running until 31 Jan.

To deploy another server, clone this repo, copy `.env`, open port `8080`, then run the same Compose command. Point the submit form at `http://SERVER_IP:8080`.

Stop:

```powershell
docker compose down
```

## Load test

k6 script: [`loadtest/flash.js`](loadtest/flash.js). Latest live report: [`loadtest/REPORT.md`](loadtest/REPORT.md).

```powershell
docker run --rm -i -v ${PWD}/loadtest:/scripts -e BASE_URL=http://8.231.122.220:8080 -e STOCK=20 -e VUS=30 grafana/k6 run /scripts/flash.js
```

`BASE_URL`, `STOCK`, and `VUS` are configurable. Sold-out `409` is a business result, not a script error.

## Automated tests

```powershell
powershell -File tests/run.ps1
```

Details: [`tests/README.md`](tests/README.md).

## Local setup without Docker for the Java services

### 1. Start MySQL and Redis

MySQL: `localhost:3306`  
Redis: `localhost:6379`

Docker Redis example:

```powershell
docker run -d --name blinkut-redis -p 6379:6379 redis:7
```

### 2. Create databases and tables

```powershell
mysql -uroot -p < db/schema.sql
```

This creates databases `inventory`, `checkout`, `catalog`, `payment`, and `notification`.

### 3. Local MySQL password

Each service except Gateway reads `application-local.properties` only when the `local` profile is active. That file is gitignored.

Create this file in each of these folders:

- `inventory-service/src/main/resources/application-local.properties`
- `checkout-service/src/main/resources/application-local.properties`
- `catalog-service/src/main/resources/application-local.properties`
- `notification-worker/src/main/resources/application-local.properties`
- `payment-mock/src/main/resources/application-local.properties`

```properties
spring.datasource.password=YOUR_MYSQL_PASSWORD
```

Do not commit the real password.

### 4. Start services

Open one terminal per service:

```powershell
cd inventory-service
mvn spring-boot:run "-Dspring-boot.run.profiles=local"

cd payment-mock
mvn spring-boot:run "-Dspring-boot.run.profiles=local"

cd checkout-service
mvn spring-boot:run "-Dspring-boot.run.profiles=local"

cd catalog-service
mvn spring-boot:run "-Dspring-boot.run.profiles=local"

cd notification-worker
mvn spring-boot:run "-Dspring-boot.run.profiles=local"

cd gateway
mvn spring-boot:run
```

Health checks:

```text
http://localhost:8080/actuator/health
http://localhost:8081/actuator/health
http://localhost:8082/actuator/health
http://localhost:8083/actuator/health
http://localhost:8084/actuator/health
http://localhost:8085/actuator/health
```

## Env example

Services read these environment variables. If a variable is missing, the default in `application.properties` is used.

```bash
MYSQL_HOST=localhost
MYSQL_PORT=3306
MYSQL_USER=root
MYSQL_PASSWORD=
REDIS_HOST=localhost
REDIS_PORT=6379
EVAL_ENDPOINTS_ENABLED=true
INTERNAL_API_KEY=dev-internal-key
WEBHOOK_SECRET=whsec_aiopen_r2_test
RESERVATION_TTL_SECONDS=120
RESERVE_MAX_PER_SECOND=30
PAYMENT_TIMEOUT_SECONDS=8
PAYMENT_DELAY_MS=400
PAYMENT_FAIL_RATE=0
WEBHOOK_TOLERANCE_SECONDS=300
INVENTORY_BASE_URL=http://localhost:8081
PAYMENT_BASE_URL=http://localhost:8085
CHECKOUT_WEBHOOK_URL=http://localhost:8082/api/payments/webhook
```

`INTERNAL_API_KEY` must match on Inventory, Checkout, and Payment.  
`WEBHOOK_SECRET` must match on Checkout and Payment.

## Live test

Use the live Gateway for public API tests:

```text
http://8.231.122.220:8080
```

Open this in the browser:

```text
http://8.231.122.220:8080/actuator/health
```

Expected: `{"status":"UP"}`. There is no website UI. `/` returns `404`. POST APIs need Postman or curl.

The happy-path examples below use the live URL. For a local run, replace `http://8.231.122.220:8080` with `http://localhost:8080`.

## Test logins

There is no static username/password. `POST /api/eval/setup` creates users and bearer tokens.

```http
POST http://8.231.122.220:8080/api/eval/setup
Content-Type: application/json

{
  "store_id": "s1",
  "product_id": "p1",
  "stock": 10,
  "users": 2
}
```

Example response:

```json
{
  "users": [
    { "id": "u_abc123", "token": "tok_..." },
    { "id": "u_def456", "token": "tok_..." }
  ]
}
```

Use one token on later calls:

```http
Authorization: Bearer tok_...
```

Tokens live in Redis as `auth:token:{token}`.

## Required public APIs

Keep these paths unchanged.

Full request and response contracts: [`docs/openapi.yaml`](docs/openapi.yaml).

| API | Auth | Service |
|---|---|---|
| `POST /api/eval/setup` | none, eval only | Inventory |
| `POST /api/cart/reserve` | Bearer token | Inventory |
| `POST /api/checkout` | Bearer token + `Idempotency-Key` | Checkout |
| `GET /api/orders/{id}` | Bearer token | Checkout |
| `POST /api/payments/webhook` | `X-Signature` | Checkout |
| `GET /api/stores/{storeId}/products` | Bearer token | Catalog |

### Happy path

Reserve:

```http
POST http://8.231.122.220:8080/api/cart/reserve
Authorization: Bearer tok_...
Content-Type: application/json

{
  "store_id": "s1",
  "product_id": "p1",
  "qty": 1
}
```

Checkout:

```http
POST http://8.231.122.220:8080/api/checkout
Authorization: Bearer tok_...
Idempotency-Key: checkout-1
Content-Type: application/json

{
  "reservation_id": "RESERVATION_ID_FROM_RESERVE"
}
```

Optional local header, only when eval is on:

```http
X-Payment-Outcome: SUCCESS
```

Allowed values: `SUCCESS`, `FAIL`, `TIMEOUT`. If omitted, checkout sends `SUCCESS`.

Then poll:

```http
GET http://8.231.122.220:8080/api/orders/ORDER_ID
Authorization: Bearer tok_...
```

Catalog:

```http
GET http://8.231.122.220:8080/api/stores/s1/products
Authorization: Bearer tok_...
```

JSON field names are snake_case: `store_id`, `product_id`, `reservation_id`.

## Internal APIs

These stay off the Gateway.

| API | Port | Header |
|---|---|---|
| `GET /internal/reservations/{id}` | 8081 | `X-Internal-Key` |
| `POST /internal/reservations/{id}/confirm` | 8081 | `X-Internal-Key` |
| `POST /internal/reservations/{id}/release` | 8081 | `X-Internal-Key` |
| `POST /internal/payments` | 8085 | `X-Internal-Key` |
| `POST /api/eval/replay` | 8083 | none, eval only |
| `POST /api/eval/config` | Gateway | none, eval only |

## Feature status

| Feature | Status |
|---|---|
| Gateway routing for required public APIs | Done |
| OpenAPI and event schemas | Done |
| Eval setup, tokens in Redis | Done |
| Atomic reserve, sold-out `409` | Done |
| Per-user reserve rate limit `429` | Done |
| Waiting room | Done |
| Reservation TTL release | Done |
| Checkout + `Idempotency-Key` | Done |
| Payment mock SUCCESS / FAIL / TIMEOUT | Done |
| Signed webhook | Done |
| Payment timeout cancel | Done |
| Catalog read model + 15s cache | Done |
| Catalog replay | Done, Catalog port `8083` only |
| Notification rows from `order.*` events | Done |
| Outbox to Redis stream `blinkut.events` | Done |
| Chaos pause/resume | Not implemented |
| DLQ replay | Not implemented |
| Prometheus / Grafana | Not implemented |
| Ops copilot | Not implemented |
| Automated API tests | Done |
| k6 load report | Done. Live run oversell `0` |
| Docker Compose | Done |
| Public deploy | Done. Live URL `http://8.231.122.220:8080` until 31 Jan |

## AI usage log

AI was used as a coding assistant during this project. The submitted code and docs were reviewed against the running services.

| Area | How AI was used |
|---|---|
| Service explanation | Walked through controllers, filters, checkout, catalog, payment, and notification |
| Local debugging | Helped with curl, Postman, MySQL, and Redis checks |
| Code changes | Added class-level `@RequestMapping`, removed Flyway after tables already existed in `db/schema.sql` |
| Docs | Service READMEs, flow diagrams, `DESIGN.md` English translation, this README, `ARCHITECTURE.md` |

The author is responsible for the design choices, the running system, and explaining every submitted line.

## Repo layout

```text
blinkut-flash-sale/
  README.md
  ARCHITECTURE.md
  DESIGN.md
  db/schema.sql
  docs/openapi.yaml
  docs/events.md
  loadtest/flash.js
  loadtest/REPORT.md
  tests/run.ps1
  docker-compose.yml
  .env.example
  gateway/
  inventory-service/
  checkout-service/
  catalog-service/
  notification-worker/
  payment-mock/
```
