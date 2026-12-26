# Simple curl — copy paste

PowerShell mein chalao. Har command ke baad screenshot lo.

Token / reservation_id / order_id response se copy karke agli command mein paste karo.

---

## Case 1 — Health

```bash
curl.exe -i https://8-231-122-220.nip.io/actuator/health
```

![alt text](image-10.png)

---

## Case 2 — Setup

```bash
curl.exe -i -X POST "https://8-231-122-220.nip.io/api/eval/setup" -H "Content-Type: application/json" -d "{\"store_id\":\"s1\",\"product_id\":\"p-live-1\",\"stock\":10,\"users\":2}"
```

![alt text](image-9.png)

Response se `token` copy karo.

---

## Case 3 — Catalog

`TOKEN` replace karo.

```bash
curl.exe -i "https://8-231-122-220.nip.io/api/stores/s1/products" -H "Authorization: Bearer TOKEN"
```

![alt text](image-11.png)

---

## Case 4 — Catalog without token

```bash
curl.exe -i "https://8-231-122-220.nip.io/api/stores/s1/products"
```

![alt text](image-12.png)

---

## Case 5 — Reserve without token

```bash
curl.exe -i -X POST "https://8-231-122-220.nip.io/api/cart/reserve" -H "Content-Type: application/json" -d "{\"store_id\":\"s1\",\"product_id\":\"p-live-1\",\"qty\":1}"
```

![alt text](image-13.png)

---

## Case 6 — Reserve

```bash
curl.exe -i -X POST "https://8-231-122-220.nip.io/api/cart/reserve" -H "Authorization: Bearer TOKEN" -H "Content-Type: application/json" -d "{\"store_id\":\"s1\",\"product_id\":\"p-live-1\",\"qty\":1}"
```

![alt text](image-14.png)

Response se `reservation_id` copy karo.

---

## Case 7 — Catalog after reserve

```bash
curl.exe -i "https://8-231-122-220.nip.io/api/stores/s1/products" -H "Authorization: Bearer TOKEN"
```

![alt text](image-15.png)
---

## Case 8 — Sold out setup

```bash
curl.exe -i -X POST "https://8-231-122-220.nip.io/api/eval/setup" -H "Content-Type: application/json" -d "{\"store_id\":\"s1\",\"product_id\":\"p-live-sold\",\"stock\":1,\"users\":2}"
```

![alt text](image-16.png)

User 1:

```bash
curl.exe -i -X POST "https://8-231-122-220.nip.io/api/cart/reserve" -H "Authorization: Bearer TOKEN1" -H "Content-Type: application/json" -d "{\"store_id\":\"s1\",\"product_id\":\"p-live-sold\",\"qty\":1}"
```

![alt text](image-17.png)

User 2:

```bash
curl.exe -i -X POST "https://8-231-122-220.nip.io/api/cart/reserve" -H "Authorization: Bearer TOKEN2" -H "Content-Type: application/json" -d "{\"store_id\":\"s1\",\"product_id\":\"p-live-sold\",\"qty\":1}"
```

![alt text](image-18.png)

---

## Case 9 — Checkout without key

`RID` replace karo.

```bash
curl.exe -i -X POST "https://8-231-122-220.nip.io/api/checkout" -H "Authorization: Bearer TOKEN" -H "Content-Type: application/json" -d "{\"reservation_id\":\"RID\"}"
```

---

## Case 10 — Checkout SUCCESS

```bash
curl.exe -i -X POST "https://8-231-122-220.nip.io/api/checkout" -H "Authorization: Bearer TOKEN" -H "Idempotency-Key: live-ok-1" -H "X-Payment-Outcome: SUCCESS" -H "Content-Type: application/json" -d "{\"reservation_id\":\"RID\"}"
```

Order id copy karo. 2 second baad:

```bash
curl.exe -i "https://8-231-122-220.nip.io/api/orders/ORDER_ID" -H "Authorization: Bearer TOKEN"
```

---

## Case 11 — Same Idempotency-Key

Case 10 wali checkout command dubara chalao. Same order id aana chahiye.

---

## Case 12 — FAIL

```bash
curl.exe -i -X POST "https://8-231-122-220.nip.io/api/eval/setup" -H "Content-Type: application/json" -d "{\"store_id\":\"s1\",\"product_id\":\"p-live-fail\",\"stock\":2,\"users\":1}"
```

```bash
curl.exe -i -X POST "https://8-231-122-220.nip.io/api/cart/reserve" -H "Authorization: Bearer TOKEN" -H "Content-Type: application/json" -d "{\"store_id\":\"s1\",\"product_id\":\"p-live-fail\",\"qty\":1}"
```

```bash
curl.exe -i -X POST "https://8-231-122-220.nip.io/api/checkout" -H "Authorization: Bearer TOKEN" -H "Idempotency-Key: live-fail-1" -H "X-Payment-Outcome: FAIL" -H "Content-Type: application/json" -d "{\"reservation_id\":\"RID\"}"
```

3 second baad order + catalog.

```bash
curl.exe -i "https://8-231-122-220.nip.io/api/orders/ORDER_ID" -H "Authorization: Bearer TOKEN"
```

```bash
curl.exe -i "https://8-231-122-220.nip.io/api/stores/s1/products" -H "Authorization: Bearer TOKEN"
```

---

## Case 13 — TIMEOUT

```bash
curl.exe -i -X POST "https://8-231-122-220.nip.io/api/eval/setup" -H "Content-Type: application/json" -d "{\"store_id\":\"s1\",\"product_id\":\"p-live-to\",\"stock\":2,\"users\":1}"
```

```bash
curl.exe -i -X POST "https://8-231-122-220.nip.io/api/cart/reserve" -H "Authorization: Bearer TOKEN" -H "Content-Type: application/json" -d "{\"store_id\":\"s1\",\"product_id\":\"p-live-to\",\"qty\":1}"
```

```bash
curl.exe -i -X POST "https://8-231-122-220.nip.io/api/checkout" -H "Authorization: Bearer TOKEN" -H "Idempotency-Key: live-to-1" -H "X-Payment-Outcome: TIMEOUT" -H "Content-Type: application/json" -d "{\"reservation_id\":\"RID\"}"
```

12 second baad:

```bash
curl.exe -i "https://8-231-122-220.nip.io/api/orders/ORDER_ID" -H "Authorization: Bearer TOKEN"
```

```bash
curl.exe -i "https://8-231-122-220.nip.io/api/stores/s1/products" -H "Authorization: Bearer TOKEN"
```

---

## Case 14 — Bad webhook

```bash
curl.exe -i -X POST "https://8-231-122-220.nip.io/api/payments/webhook" -H "Content-Type: application/json" -H "X-Signature: t=1,v1=deadbeef" -d "{\"event_id\":\"evt-bad\",\"payment_id\":\"pay-bad\",\"order_id\":\"ord-bad\",\"reservation_id\":\"res-bad\",\"status\":\"SUCCEEDED\"}"
```

---

## Case 15 — Unknown product

```bash
curl.exe -i -X POST "https://8-231-122-220.nip.io/api/cart/reserve" -H "Authorization: Bearer TOKEN" -H "Content-Type: application/json" -d "{\"store_id\":\"s1\",\"product_id\":\"no-such-product\",\"qty\":1}"
```

---

## Case 16 — qty 0

```bash
curl.exe -i -X POST "https://8-231-122-220.nip.io/api/cart/reserve" -H "Authorization: Bearer TOKEN" -H "Content-Type: application/json" -d "{\"store_id\":\"s1\",\"product_id\":\"p-live-1\",\"qty\":0}"
```

---

## Case 17 — TTL

```bash
curl.exe -i -X POST "https://8-231-122-220.nip.io/api/eval/setup" -H "Content-Type: application/json" -d "{\"store_id\":\"s1\",\"product_id\":\"p-live-ttl\",\"stock\":2,\"users\":1}"
```

```bash
curl.exe -i -X POST "https://8-231-122-220.nip.io/api/cart/reserve" -H "Authorization: Bearer TOKEN" -H "Content-Type: application/json" -d "{\"store_id\":\"s1\",\"product_id\":\"p-live-ttl\",\"qty\":1}"
```

125 second wait. Checkout mat karna us dauran.

```bash
curl.exe -i -X POST "https://8-231-122-220.nip.io/api/checkout" -H "Authorization: Bearer TOKEN" -H "Idempotency-Key: live-ttl-1" -H "Content-Type: application/json" -d "{\"reservation_id\":\"RID\"}"
```

---

## Case 18 — Waiting room config

```bash
curl.exe -i -X POST "https://8-231-122-220.nip.io/api/eval/config" -H "Content-Type: application/json" -d "{\"reserve_max_inflight\":1}"
```

Wapas:

```bash
curl.exe -i -X POST "https://8-231-122-220.nip.io/api/eval/config" -H "Content-Type: application/json" -d "{\"reserve_max_inflight\":200}"
```

---

## Case 19 — Replay on public URL

```bash
curl.exe -i -X POST "https://8-231-122-220.nip.io/api/eval/replay"
```
