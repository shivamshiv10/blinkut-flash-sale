# Gateway Service

This file is for anyone new to the project. It explains what the Gateway does, why it exists, and how a request moves through the system.

## In one line

**The Gateway is Blinkut's public entry point.** The app, browser, or test script sends every public API call to one Gateway address. Live: `https://8-231-122-220.nip.io`. Local: `http://localhost:8080`. The Gateway reads the URL, forwards the request to the right service, and returns that service's response.

The Gateway does not keep stock, orders, payments, or catalog data.

## Why it exists

This project has separate services, and each one has its own port:

| Service | Port | Job |
|---|---|---|
| Gateway | 8080 | Public entry |
| Inventory | 8081 | Stock and reservation |
| Checkout | 8082 | Order and payment webhook |
| Catalog | 8083 | Read a store's products |
| Notification | 8084 | Listen for order events |
| Payment mock | 8085 | Fake payment |

Without a gateway, the app would have to remember a separate address for every service. That is hard during a festival spike:

- The client would need to know ports 8081, 8082, and 8083.
- If a service port changes later, every client breaks.
- Internal APIs such as `/internal/reservations/.../confirm` would be open to the outside.

With the Gateway, the client needs only **one address**. Live that address is `https://8-231-122-220.nip.io`. Locally it is `http://localhost:8080`.

The assignment also asks for this: the required public APIs should live on one host.

## Diagram — request path

![Gateway Flow Blinkut](docs/gateway-flow.png)

The client does not call Inventory, Checkout, or Catalog directly. It calls the Gateway. Checkout then calls Inventory and Payment from inside the system.

The notification worker and payment mock are not public. Their work happens internally. The payment mock sends the webhook straight to Checkout `:8082`. An outside caller can send the webhook to the Gateway: live `https://8-231-122-220.nip.io/api/payments/webhook`, local `http://localhost:8080/api/payments/webhook`.

## How the Gateway chooses a service

The whole decision lives in `application.properties`. There is no business logic in Java. `GatewayApplication` only starts Spring Boot.

```properties
# /api/eval/setup, /api/eval/config and /api/cart/...  -> Inventory 8081
# /api/checkout, /api/orders/..., /api/payments/webhook -> Checkout 8082
# /api/stores/... -> Catalog 8083
```

| Client calls this | Gateway forwards to |
|---|---|
| `POST /api/eval/setup` | Inventory `:8081` |
| `POST /api/eval/config` | Inventory `:8081` |
| `POST /api/cart/reserve` | Inventory `:8081` |
| `POST /api/checkout` | Checkout `:8082` |
| `GET /api/orders/{id}` | Checkout `:8082` |
| `POST /api/payments/webhook` | Checkout `:8082` |
| `GET /api/stores/{storeId}/products` | Catalog `:8083` |
| `GET /actuator/health` | Gateway itself |

These paths stay off the Gateway, because they are service-to-service work:

- Inventory: `/internal/reservations/{id}`, `/confirm`, `/release`
- Payment mock: `/internal/payments`
- Catalog: `/api/eval/replay`

## Example 1 — reserve a product

The user adds an item to the cart. The app sends this request:

```http
POST https://8-231-122-220.nip.io/api/cart/reserve
Authorization: Bearer <token>
Content-Type: application/json

{
  "storeId": "s3",
  "productId": "p3",
  "qty": 1
}
```

The Gateway sees that the path is `/api/cart/reserve`, which matches `/api/cart/**`. So it forwards the request to Inventory `:8081`.

Inventory checks stock:

- if stock remains, it returns `200` and a `reservation_id`
- if stock is gone, it returns `409`
- if there are too many requests, it returns `429` and `Retry-After`

The Gateway returns that response to the app. Inventory made the stock decision. The Gateway only delivered the request.

## Example 2 — view a store's products

```http
GET https://8-231-122-220.nip.io/api/stores/s3/products
Authorization: Bearer <token>
```

The path matches `/api/stores/**`, so the Gateway forwards the request to Catalog `:8083`. Catalog returns products and available stock from cache.

## Example 3 — checkout

```http
POST https://8-231-122-220.nip.io/api/checkout
Authorization: Bearer <token>
Idempotency-Key: order-123
Content-Type: application/json

{
  "reservationId": "..."
}
```

The Gateway forwards this to Checkout `:8082`. Checkout creates the order, starts payment, and returns the `order id` and `status`. If the same `Idempotency-Key` arrives again, the same order is returned.

After payment, the mock sends this webhook:

```http
POST https://8-231-122-220.nip.io/api/payments/webhook
X-Signature: t=<unix>,v1=<hmac>
```

The Gateway also forwards the webhook to Checkout. If payment succeeds, the order becomes `CONFIRMED`.

## Example 4 — opening `/` in the browser

`https://8-231-122-220.nip.io/` has no route, so the Gateway returns `404`. Locally the same check is `http://localhost:8080/`.

This does not mean the Gateway is down. The Gateway is not a website. The health check is here:

```text
https://8-231-122-220.nip.io/actuator/health
```

Local health: `http://localhost:8080/actuator/health`.

An API works only when the service behind it is also running. If only the Gateway is up and Inventory is down, `/api/cart/reserve` will fail.

## What the Gateway does, and what the services do

| Job | Who does it |
|---|---|
| Keep one public URL | Gateway |
| Choose a service from the path | Gateway |
| Report health | Gateway |
| Reserve / confirm / release stock | Inventory |
| Create the order, idempotency, verify webhook | Checkout |
| Show products and stock | Catalog |
| Check the login token | Inventory, Checkout, Catalog |

This project's Gateway does not have auth, rate limiting, or a database yet. Each service checks the token itself. The Gateway's job is routing.

## Where the code lives

```text
gateway/
  pom.xml
  src/main/java/com/blinkut/gateway/GatewayApplication.java
  src/main/resources/application.properties
```

- `GatewayApplication.java` — starts the service
- `application.properties` — port `8080` and the three routes
- `pom.xml` — Spring Cloud Gateway and Actuator

## How to run it

Start Inventory, Checkout, and Catalog first. Then:

```powershell
cd C:\Code\blinkut-flash-sale\gateway
mvn spring-boot:run
```

Running `GatewayApplication` from IntelliJ also works. The Gateway is ready when the log shows:

```text
Netty started on port 8080
Started GatewayApplication
```

After that, the local public API is `http://localhost:8080`. The live public API is `https://8-231-122-220.nip.io`.
