# Live curl cases — screenshot evidence

Hit these yourself on the live URL. After each command, screenshot the full terminal: command, HTTP status, and JSON body.

Live Gateway: `https://8-231-122-220.nip.io`

There is no UI. Browser is only for health. Every other case is `curl.exe` in PowerShell.

Public HTTPS goes through Caddy to Gateway `8080`. Inventory `8081`, Checkout `8082`, Catalog `8083`, Notification `8084`, Payment `8085` stay inside the VM. Public curls still exercise those services, because Gateway forwards the call.

Use a **new** `product_id` and a **new** `Idempotency-Key` every run.

---

## PowerShell setup

```powershell
$B = "https://8-231-122-220.nip.io"
$T = "$env:TEMP\blinkut-curl"
New-Item -ItemType Directory -Force -Path $T | Out-Null
```

`-i` prints status + headers. That is what you screenshot.

---

## Case 1 — Gateway health

Service: Gateway

```powershell
curl.exe -i "$B/actuator/health"
```

Pass: `HTTP/1.1 200` and `{"status":"UP"}`

Browser screenshot also counts:

```text
https://8-231-122-220.nip.io/actuator/health
```

---

## Case 2 — Setup stock and tokens

Service: Gateway → Inventory

```powershell
@'
{"store_id":"s1","product_id":"p-live-1","stock":10,"users":2}
'@ | Set-Content -Encoding ascii "$T\setup.json"

curl.exe -i -X POST "$B/api/eval/setup" -H "Content-Type: application/json" --data-binary "@$T\setup.json"
```

Pass: `200`, two users with `token`.

Copy token 1 and token 2:

```powershell
$TOK1 = "tok_PASTE_FIRST_TOKEN"
$TOK2 = "tok_PASTE_SECOND_TOKEN"
```

---

## Case 3 — Catalog after setup

Service: Gateway → Catalog

Wait 2 seconds after setup.

```powershell
curl.exe -i "$B/api/stores/s1/products" -H "Authorization: Bearer $TOK1"
```

Pass: `200`, product `p-live-1` has `"available":10`

---

## Case 4 — Catalog without token

Service: Gateway → Catalog

```powershell
curl.exe -i "$B/api/stores/s1/products"
```

Pass: `401`

---

## Case 5 — Reserve without token

Service: Gateway → Inventory

```powershell
@'
{"store_id":"s1","product_id":"p-live-1","qty":1}
'@ | Set-Content -Encoding ascii "$T\reserve.json"

curl.exe -i -X POST "$B/api/cart/reserve" -H "Content-Type: application/json" --data-binary "@$T\reserve.json"
```

Pass: `401`

---

## Case 6 — Reserve success

Service: Gateway → Inventory

```powershell
curl.exe -i -X POST "$B/api/cart/reserve" -H "Authorization: Bearer $TOK1" -H "Content-Type: application/json" --data-binary "@$T\reserve.json"
```

Pass: `200` and `reservation_id`

```powershell
$RID = "PASTE_RESERVATION_ID"
```

---

## Case 7 — Catalog after reserve

Service: Gateway → Catalog  
Inventory event updates Catalog. Wait 2 seconds.

```powershell
curl.exe -i "$B/api/stores/s1/products" -H "Authorization: Bearer $TOK1"
```

Pass: `p-live-1` has `"available":9`

---

## Case 8 — Last unit, sold out

Service: Gateway → Inventory

New product, stock 1, two users.

```powershell
@'
{"store_id":"s1","product_id":"p-live-sold","stock":1,"users":2}
'@ | Set-Content -Encoding ascii "$T\setup-sold.json"

curl.exe -i -X POST "$B/api/eval/setup" -H "Content-Type: application/json" --data-binary "@$T\setup-sold.json"
```

Paste the two tokens, then:

```powershell
$S1 = "tok_PASTE_SOLD_USER1"
$S2 = "tok_PASTE_SOLD_USER2"

@'
{"store_id":"s1","product_id":"p-live-sold","qty":1}
'@ | Set-Content -Encoding ascii "$T\reserve-sold.json"

curl.exe -i -X POST "$B/api/cart/reserve" -H "Authorization: Bearer $S1" -H "Content-Type: application/json" --data-binary "@$T\reserve-sold.json"

curl.exe -i -X POST "$B/api/cart/reserve" -H "Authorization: Bearer $S2" -H "Content-Type: application/json" --data-binary "@$T\reserve-sold.json"
```

Pass: first `200`, second `409` and `SOLD_OUT`

---

## Case 9 — Checkout without Idempotency-Key

Service: Gateway → Checkout

Use `$RID` from Case 6.

```powershell
@"
{"reservation_id":"$RID"}
"@ | Set-Content -Encoding ascii "$T\checkout.json"

curl.exe -i -X POST "$B/api/checkout" -H "Authorization: Bearer $TOK1" -H "Content-Type: application/json" --data-binary "@$T\checkout.json"
```

Pass: `400`

---

## Case 10 — Happy path SUCCESS

Service: Gateway → Checkout → Payment mock → Inventory

```powershell
curl.exe -i -X POST "$B/api/checkout" -H "Authorization: Bearer $TOK1" -H "Idempotency-Key: live-ok-1" -H "X-Payment-Outcome: SUCCESS" -H "Content-Type: application/json" --data-binary "@$T\checkout.json"
```

Pass: `200`, `"status":"PENDING_PAYMENT"` or already moving to confirm.

```powershell
$OID = "PASTE_ORDER_ID"
```

Wait 2 seconds, then poll:

```powershell
curl.exe -i "$B/api/orders/$OID" -H "Authorization: Bearer $TOK1"
```

Pass: `"status":"CONFIRMED"`

---

## Case 11 — GET order

Service: Gateway → Checkout

```powershell
curl.exe -i "$B/api/orders/$OID" -H "Authorization: Bearer $TOK1"
```

Pass: `200`, same order id, `CONFIRMED`

---

## Case 12 — Same Idempotency-Key twice

Service: Gateway → Checkout

```powershell
curl.exe -i -X POST "$B/api/checkout" -H "Authorization: Bearer $TOK1" -H "Idempotency-Key: live-ok-1" -H "X-Payment-Outcome: SUCCESS" -H "Content-Type: application/json" --data-binary "@$T\checkout.json"
```

Pass: `200`, same order `id` as Case 10. No second order.

---

## Case 13 — Payment FAIL, stock back

Service: Gateway → Checkout → Payment mock → Inventory → Catalog

```powershell
@'
{"store_id":"s1","product_id":"p-live-fail","stock":2,"users":1}
'@ | Set-Content -Encoding ascii "$T\setup-fail.json"

curl.exe -i -X POST "$B/api/eval/setup" -H "Content-Type: application/json" --data-binary "@$T\setup-fail.json"
```

```powershell
$FTOK = "tok_PASTE_FAIL_TOKEN"

@'
{"store_id":"s1","product_id":"p-live-fail","qty":1}
'@ | Set-Content -Encoding ascii "$T\reserve-fail.json"

curl.exe -i -X POST "$B/api/cart/reserve" -H "Authorization: Bearer $FTOK" -H "Content-Type: application/json" --data-binary "@$T\reserve-fail.json"
```

```powershell
$FRID = "PASTE_FAIL_RESERVATION_ID"

@"
{"reservation_id":"$FRID"}
"@ | Set-Content -Encoding ascii "$T\checkout-fail.json"

curl.exe -i -X POST "$B/api/checkout" -H "Authorization: Bearer $FTOK" -H "Idempotency-Key: live-fail-1" -H "X-Payment-Outcome: FAIL" -H "Content-Type: application/json" --data-binary "@$T\checkout-fail.json"
```

```powershell
$FOID = "PASTE_FAIL_ORDER_ID"
Start-Sleep -Seconds 3
curl.exe -i "$B/api/orders/$FOID" -H "Authorization: Bearer $FTOK"
curl.exe -i "$B/api/stores/s1/products" -H "Authorization: Bearer $FTOK"
```

Pass: order `"FAILED"`, catalog `p-live-fail` `"available":2`

---

## Case 14 — Payment TIMEOUT, stock back

Service: Gateway → Checkout → Payment mock sends no webhook → Checkout cancels → Inventory → Catalog

```powershell
@'
{"store_id":"s1","product_id":"p-live-to","stock":2,"users":1}
'@ | Set-Content -Encoding ascii "$T\setup-to.json"

curl.exe -i -X POST "$B/api/eval/setup" -H "Content-Type: application/json" --data-binary "@$T\setup-to.json"
```

```powershell
$TTOK = "tok_PASTE_TIMEOUT_TOKEN"

@'
{"store_id":"s1","product_id":"p-live-to","qty":1}
'@ | Set-Content -Encoding ascii "$T\reserve-to.json"

curl.exe -i -X POST "$B/api/cart/reserve" -H "Authorization: Bearer $TTOK" -H "Content-Type: application/json" --data-binary "@$T\reserve-to.json"
```

```powershell
$TRID = "PASTE_TIMEOUT_RESERVATION_ID"

@"
{"reservation_id":"$TRID"}
"@ | Set-Content -Encoding ascii "$T\checkout-to.json"

curl.exe -i -X POST "$B/api/checkout" -H "Authorization: Bearer $TTOK" -H "Idempotency-Key: live-to-1" -H "X-Payment-Outcome: TIMEOUT" -H "Content-Type: application/json" --data-binary "@$T\checkout-to.json"
```

Wait 12 seconds:

```powershell
$TOID = "PASTE_TIMEOUT_ORDER_ID"
Start-Sleep -Seconds 12
curl.exe -i "$B/api/orders/$TOID" -H "Authorization: Bearer $TTOK"
curl.exe -i "$B/api/stores/s1/products" -H "Authorization: Bearer $TTOK"
```

Pass: order `"CANCELLED"`, catalog `p-live-to` `"available":2`

---

## Case 15 — Bad webhook signature

Service: Gateway → Checkout

```powershell
@'
{"event_id":"evt-bad","payment_id":"pay-bad","order_id":"ord-bad","reservation_id":"res-bad","status":"SUCCEEDED"}
'@ | Set-Content -Encoding ascii "$T\webhook-bad.json"

curl.exe -i -X POST "$B/api/payments/webhook" -H "Content-Type: application/json" -H "X-Signature: t=1,v1=deadbeef" --data-binary "@$T\webhook-bad.json"
```

Pass: `401` and `INVALID_SIGNATURE`

---

## Case 16 — Signed webhook + duplicate event_id

Service: Gateway → Checkout

Use the CONFIRMED order from Case 10. HMAC must match the **exact** raw body bytes.

```powershell
$WH = '{"event_id":"evt-live-dup-1","payment_id":"pay-live-dup-1","order_id":"' + $OID + '","reservation_id":"' + $RID + '","status":"SUCCEEDED"}'
[IO.File]::WriteAllText("$T\webhook-ok.json", $WH)

$secret = "whsec_aiopen_r2_test"
$t = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds()
$bodyBytes = [IO.File]::ReadAllBytes("$T\webhook-ok.json")
$hmac = New-Object System.Security.Cryptography.HMACSHA256
$hmac.Key = [Text.Encoding]::UTF8.GetBytes($secret)
$payload = [Text.Encoding]::UTF8.GetBytes("$t." + [Text.Encoding]::UTF8.GetString($bodyBytes))
$hex = ([BitConverter]::ToString($hmac.ComputeHash($payload)) -replace "-", "").ToLowerInvariant()
$SIG = "t=$t,v1=$hex"

curl.exe -i -X POST "$B/api/payments/webhook" -H "Content-Type: application/json" -H "X-Signature: $SIG" --data-binary "@$T\webhook-ok.json"
curl.exe -i -X POST "$B/api/payments/webhook" -H "Content-Type: application/json" -H "X-Signature: $SIG" --data-binary "@$T\webhook-ok.json"
curl.exe -i "$B/api/orders/$OID" -H "Authorization: Bearer $TOK1"
```

Pass: both webhook calls `200` `{"status":"ok"}`, order still `CONFIRMED`

If the first signed call returns `401`, the body file has a BOM or extra newline. Recreate the file with `[IO.File]::WriteAllText`.

---

## Case 17 — Unknown product

Service: Gateway → Inventory

```powershell
@'
{"store_id":"s1","product_id":"p-does-not-exist","qty":1}
'@ | Set-Content -Encoding ascii "$T\reserve-missing.json"

curl.exe -i -X POST "$B/api/cart/reserve" -H "Authorization: Bearer $TOK1" -H "Content-Type: application/json" --data-binary "@$T\reserve-missing.json"
```

Pass: `404` and `PRODUCT_NOT_FOUND`

---

## Case 18 — qty less than 1

Service: Gateway → Inventory

```powershell
@'
{"store_id":"s1","product_id":"p-live-1","qty":0}
'@ | Set-Content -Encoding ascii "$T\reserve-badqty.json"

curl.exe -i -X POST "$B/api/cart/reserve" -H "Authorization: Bearer $TOK1" -H "Content-Type: application/json" --data-binary "@$T\reserve-badqty.json"
```

Pass: `400`

---

## Case 19 — Reservation TTL

Service: Gateway → Inventory scheduler → Checkout

```powershell
@'
{"store_id":"s1","product_id":"p-live-ttl","stock":2,"users":1}
'@ | Set-Content -Encoding ascii "$T\setup-ttl.json"

curl.exe -i -X POST "$B/api/eval/setup" -H "Content-Type: application/json" --data-binary "@$T\setup-ttl.json"
```

```powershell
$TTLTOK = "tok_PASTE_TTL_TOKEN"

@'
{"store_id":"s1","product_id":"p-live-ttl","qty":1}
'@ | Set-Content -Encoding ascii "$T\reserve-ttl.json"

curl.exe -i -X POST "$B/api/cart/reserve" -H "Authorization: Bearer $TTLTOK" -H "Content-Type: application/json" --data-binary "@$T\reserve-ttl.json"
```

Do **not** checkout yet. Wait 125 seconds.

```powershell
$TTLRID = "PASTE_TTL_RESERVATION_ID"
Start-Sleep -Seconds 125

@"
{"reservation_id":"$TTLRID"}
"@ | Set-Content -Encoding ascii "$T\checkout-ttl.json"

curl.exe -i -X POST "$B/api/checkout" -H "Authorization: Bearer $TTLTOK" -H "Idempotency-Key: live-ttl-1" -H "Content-Type: application/json" --data-binary "@$T\checkout-ttl.json"
curl.exe -i "$B/api/stores/s1/products" -H "Authorization: Bearer $TTLTOK"
```

Pass: checkout `409`, catalog `p-live-ttl` `"available":2`

---

## Case 20 — Concurrent hammer, oversell 0

Service: Gateway → Inventory

One curl at a time will not prove concurrency. Run this block. It setups 10 stock / 20 users and fires 20 reserves together.

```powershell
@'
{"store_id":"s1","product_id":"p-live-ham","stock":10,"users":20}
'@ | Set-Content -Encoding ascii "$T\setup-ham.json"

$setup = curl.exe -s -X POST "$B/api/eval/setup" -H "Content-Type: application/json" --data-binary "@$T\setup-ham.json" | ConvertFrom-Json
@'
{"store_id":"s1","product_id":"p-live-ham","qty":1}
'@ | Set-Content -Encoding ascii "$T\reserve-ham.json"

$jobs = foreach ($u in $setup.users) {
  Start-Job -ScriptBlock {
    param($B, $Token, $File)
    curl.exe -s -i -X POST "$B/api/cart/reserve" -H "Authorization: Bearer $Token" -H "Content-Type: application/json" --data-binary "@$File"
  } -ArgumentList $B, $u.token, "$T\reserve-ham.json"
}
$jobs | Wait-Job | Receive-Job
$jobs | Remove-Job

Start-Sleep -Seconds 2
curl.exe -i "$B/api/stores/s1/products" -H "Authorization: Bearer $($setup.users[0].token)"
```

Pass: 10 responses `200`, 10 responses `409`. Catalog `p-live-ham`: `available 0`, `reserved 10`. Screenshot the job output and the catalog call.

If Start-Job is slow and you get fewer than 10 successes, run Case 21 k6 instead. k6 is the concurrency evidence.

---

## Case 21 — k6 load test

Service: all public buy path

```powershell
docker run --rm -i -v ${PWD}/loadtest:/scripts -e BASE_URL=https://8-231-122-220.nip.io -e STOCK=20 -e VUS=30 grafana/k6 run /scripts/flash.js
```

Pass screenshot: `reserve_200` 20, `sold_out_409` 10, `order_confirmed` 20, oversell `0` in the last JSON line.

---

## Case 22 — Waiting room

Service: Gateway → Inventory

Set cap to 1, fire parallel reserves, then restore cap to 200.

```powershell
@'
{"reserve_max_inflight":1}
'@ | Set-Content -Encoding ascii "$T\cfg1.json"

curl.exe -i -X POST "$B/api/eval/config" -H "Content-Type: application/json" --data-binary "@$T\cfg1.json"
```

```powershell
@'
{"store_id":"s1","product_id":"p-live-wr","stock":20,"users":8}
'@ | Set-Content -Encoding ascii "$T\setup-wr.json"

$wr = curl.exe -s -X POST "$B/api/eval/setup" -H "Content-Type: application/json" --data-binary "@$T\setup-wr.json" | ConvertFrom-Json
@'
{"store_id":"s1","product_id":"p-live-wr","qty":1}
'@ | Set-Content -Encoding ascii "$T\reserve-wr.json"

$jobs = foreach ($u in $wr.users) {
  Start-Job -ScriptBlock {
    param($B, $Token, $File)
    curl.exe -s -i -X POST "$B/api/cart/reserve" -H "Authorization: Bearer $Token" -H "Content-Type: application/json" --data-binary "@$File"
  } -ArgumentList $B, $u.token, "$T\reserve-wr.json"
}
$jobs | Wait-Job | Receive-Job
$jobs | Remove-Job
```

Pass: some `200`, some `429`, header `Retry-After: 1`, body `WAITING_ROOM` and `"waiting_room":true`

Restore immediately:

```powershell
@'
{"reserve_max_inflight":200}
'@ | Set-Content -Encoding ascii "$T\cfg200.json"

curl.exe -i -X POST "$B/api/eval/config" -H "Content-Type: application/json" --data-binary "@$T\cfg200.json"
```

If every reserve is `200`, the jobs were not parallel. Screenshot k6/waiting-room only after you see at least one `429`.

---

## Case 23 — Per-user rate limit

Service: Gateway → Inventory

Same user, more than 30 reserves in one second. Sequential curl is too slow. Use k6:

Save is already not needed. Run:

```powershell
@'
import http from "k6/http";
const BASE = __ENV.BASE_URL;
export const options = { scenarios: { burst: { executor: "shared-iterations", vus: 40, iterations: 40, maxDuration: "10s" } } };
export function setup() {
  const product = "p-live-rl-" + Date.now();
  const setup = http.post(BASE + "/api/eval/setup", JSON.stringify({ store_id: "s1", product_id: product, stock: 80, users: 1 }), { headers: { "Content-Type": "application/json" } });
  return { token: setup.json().users[0].token, product };
}
export default function (data) {
  const res = http.post(BASE + "/api/cart/reserve", JSON.stringify({ store_id: "s1", product_id: data.product, qty: 1 }), { headers: { "Content-Type": "application/json", Authorization: "Bearer " + data.token } });
  if (res.status === 429) console.log(res.status + " Retry-After=" + res.headers["Retry-After"] + " " + res.body);
}
'@ | Set-Content -Encoding ascii "$T\ratelimit.js"

docker run --rm -i -v "${T}:/scripts" -e BASE_URL=https://8-231-122-220.nip.io grafana/k6 run /scripts/ratelimit.js
```

Pass: log lines with `429`, `Retry-After=1`, `RATE_LIMITED`

---

## Case 24 — Replay is not public

Service: Catalog replay is on `8083`, not Gateway

```powershell
curl.exe -i -X POST "$B/api/eval/replay"
```

Pass: `404` on the live public URL. Replay exists only on Catalog port `8083` inside the VM.

---

## Case 25 — Automated script

```powershell
powershell -File tests/run.ps1
```

Pass: `Passed: 12` `Failed: 0`

---

## Which service each public curl hits

| Case | Public curl | Service behind Gateway |
|---|---|---|
| 1 | `/actuator/health` | Gateway |
| 2, 5, 6, 8, 17, 18, 19, 20, 22, 23 | setup / reserve / config | Inventory |
| 3, 4, 7 | `/api/stores/s1/products` | Catalog |
| 9–14 | checkout / orders | Checkout |
| 10, 13, 14 | payment outcome | Payment mock, then Checkout webhook |
| 15, 16 | `/api/payments/webhook` | Checkout |
| 10–14 catalog reads | products after pay | Catalog via Redis events |
| Notification | no public curl | Worker writes MySQL from `order.*` events |

Internal APIs are not on the live URL:

| API | Port |
|---|---|
| `GET/POST /internal/reservations/**` | 8081 |
| `POST /internal/payments` | 8085 |
| `POST /api/eval/replay` | 8083 |

Do not try those from the internet. They are closed on purpose.

---

## Screenshot list

1. Health `UP`
2. Setup tokens
3. Catalog after setup
4. Catalog `401`
5. Reserve `401`
6. Reserve `200`
7. Catalog after reserve
8. Sold out `409`
9. Checkout `400` missing key
10. Checkout `200`
11. Order `CONFIRMED`
12. Same idempotency key, same order id
13. Order `FAILED` + catalog stock back
14. Order `CANCELLED` + catalog stock back
15. Webhook `401`
16. Signed webhook `200` twice
17. Unknown product `404`
18. qty `0` → `400`
19. TTL checkout `409`
20. Hammer or k6 oversell `0`
21. Waiting room `429`
22. Rate limit `429`
23. Replay on Gateway `404`
24. `tests/run.ps1` 12/12
25. Incognito health
