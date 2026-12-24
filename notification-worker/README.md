# Notification Worker

This file is for anyone new to the project. It explains what Notification does, why it exists, and how an order event becomes a notification row.

## In one line

**Notification worker records the order result for the customer.** It runs on port `8084`. It has no public API. Checkout publishes `order.*` events to Redis. Notification reads those events and inserts a row in MySQL.

## Why it exists

After checkout, the customer needs to know whether the order is pending, confirmed, failed, or cancelled. Checkout should not wait for that message to be stored. It only publishes an event. Notification picks the event up on its own.

- Checkout stays free to finish the order.
- A duplicate event does not create two notification rows.
- Inventory stock events are ignored. Catalog handles those.

Notification does not send email or SMS in this project. The proof is the `notifications` table.

## Diagram — notification flow

![Notification Flow Blinkut](docs/notification-flow.png)

Checkout writes an `order.*` event to its outbox. The publisher sends that event to Redis stream `blinkut.events`. Notification reads the stream every 400 ms. If the event is new and starts with `order.`, Notification inserts one row.

## What Notification stores

Notification uses the MySQL database `notification`. This table must already exist. The service does not create it on startup. The schema is in `db/schema.sql`.

| Table | Job |
|---|---|
| `notifications` | One row per consumed order event |

Notification columns:

| Column | Meaning |
|---|---|
| `id` | Notification row id |
| `event_id` | Unique event id from Checkout |
| `order_id` | Order this message is about |
| `user_id` | Customer |
| `type` | `order.pending`, `order.confirmed`, `order.failed`, or `order.cancelled` |
| `message` | `Order {orderId} {status}` |
| `created_at` | When Notification saved the row |

`event_id` is unique. The same event cannot be stored twice.

Notification also uses Redis stream `blinkut.events` with consumer group `notification`.

## APIs

Notification has no public API and no internal business API. The Gateway does not route anything to port `8084`. On the live VM this port is not public.

The only HTTP endpoint is health. Local:

```text
http://localhost:8084/actuator/health
```

To test Notification, run a checkout on the Gateway, then read MySQL. Live public checkout goes to `https://8-231-122-220.nip.io`.

## Step 1 — Checkout publishes an order event

When Checkout changes an order, it writes one of these events:

| Event | When | Typical message status |
|---|---|---|
| `order.pending` | Checkout creates the order | `PENDING_PAYMENT` |
| `order.confirmed` | Payment success | `CONFIRMED` |
| `order.failed` | Payment fail | `FAILED` |
| `order.cancelled` | Payment timeout | `CANCELLED` |

Checkout `OutboxPublisher` sends the event to `blinkut.events`.

## Step 2 — consume the event

`OrderEventConsumer` runs every 400 ms. It reads new records from `blinkut.events` using consumer group `notification`.

For each event Notification:

1. Ignores anything that does not start with `order.`. Inventory events such as `inventory.reserved` are skipped.
2. Skips an `event_id` that is already in `notifications`.
3. Inserts a row with order id, user id, type, and message.
4. Acknowledges the stream record.

Example rows after a successful checkout:

| type | message |
|---|---|
| `order.pending` | `Order 94a02d4b-... PENDING_PAYMENT` |
| `order.confirmed` | `Order 94a02d4b-... CONFIRMED` |

## Step 3 — check MySQL

```sql
USE notification;
SELECT id, event_id, order_id, user_id, type, message, created_at
FROM notifications
ORDER BY created_at DESC;
```

A successful checkout should add `order.pending`, then `order.confirmed` for the same `order_id`. A failed payment should add `order.pending`, then `order.failed`.

## What Notification does, and what other services do

| Job | Who does it |
|---|---|
| Create and update the order | Checkout |
| Publish `order.*` events | Checkout |
| Store the notification row | Notification |
| Keep stock | Inventory |
| Show products | Catalog |
| Public HTTP entry | Gateway |

## application.properties

`src/main/resources/application.properties` holds Notification settings. Spring reads this file when the service starts.

A second file, `application-local.properties`, loads only when the `local` profile is active. That file holds the local MySQL password.

### Profile `local`

| File | When it loads |
|---|---|
| `application.properties` | Always |
| `application-local.properties` | Only when profile is `local` |

Start Notification with the local profile:

```text
--spring.profiles.active=local
```

### Port and name

```properties
server.port=8084
spring.application.name=notification-worker
```

### MySQL

```properties
spring.datasource.url=jdbc:mysql://localhost:3306/notification?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC
spring.datasource.username=${MYSQL_USER:root}
spring.datasource.password=${MYSQL_PASSWORD:}
```

Notification connects to the MySQL database `notification`.

### Redis

```properties
spring.data.redis.host=localhost
spring.data.redis.port=6379
```

Notification uses Redis only to read `blinkut.events`. It does not check user tokens, because it has no public API.

### JPA

```properties
spring.jpa.hibernate.ddl-auto=none
spring.jpa.open-in-view=false
spring.jpa.properties.hibernate.jdbc.time_zone=Asia/Kolkata
```

- `ddl-auto=none` — Hibernate does not create or change tables. The `notifications` table must already exist.

### Health

```properties
management.endpoints.web.exposure.include=health
```

```text
http://localhost:8084/actuator/health
```

## Code map

```text
notification-worker/
  src/main/java/com/blinkut/notification/
    NotificationApplication.java
    consumer/OrderEventConsumer.java
    service/impl/NotificationServiceImpl.java
    repository/NotificationRepository.java
    entity/NotificationRecord.java
  src/main/resources/application.properties
  src/main/resources/application-local.properties
  docs/notification-flow.png
```

| File | What to read it for |
|---|---|
| `OrderEventConsumer` | Redis stream poll |
| `NotificationServiceImpl` | Filter `order.*` events and insert a row |
| `NotificationRecord` | Table mapping |
| `application.properties` | Port, MySQL, Redis |

## How to run it

MySQL and Redis must already be running. Checkout should also be running if you want new order events. The `notification` database table must already exist. Then:

```powershell
cd C:\Code\blinkut-flash-sale\notification-worker
mvn spring-boot:run "-Dspring-boot.run.profiles=local"
```

Notification is ready when it is listening on port `8084`. There is no Postman call for the business flow. After checkout on the Gateway, check the `notifications` table. Live checkout uses `https://8-231-122-220.nip.io`.
