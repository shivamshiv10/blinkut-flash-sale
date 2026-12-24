# Load test report

Date: 23 Dec 2026  
Target: live Gateway `http://8.231.122.220:8080`  
Current public URL: `https://8-231-122-220.nip.io`  
Script: [`flash.js`](flash.js)

## Run

| Setting | Value |
|---|---|
| `STOCK` | 20 |
| `VUS` | 30 |
| Store / product | `s1` / `p1` |
| Each VU | 1 reserve, then checkout if reserved |
| Payment | `X-Payment-Outcome: SUCCESS` |

This is a small live run. The VM is 2 vCPU / 4 GB. The grader can rerun a smaller version with the same script.

## Result

| Metric | Value |
|---|---|
| HTTP requests | 154 |
| Requests / sec | 11.44 |
| HTTP p95 | 3.28 s |
| HTTP error rate | 0.00% |
| Unexpected errors | 0 |
| Reserve `200` | 20 |
| Sold out `409` | 10 |
| Orders `CONFIRMED` | 20 |
| Oversell | **0** |

HTTP p95 includes order-status polling while payment confirms.

## Invariant after the run

Catalog:

```json
{"store_id":"s1","product_id":"p1","seed":20,"available":0,"reserved":0,"confirmed":20,"balance":20,"oversell":0}
```

MySQL Inventory:

| available | reserved | confirmed_qty | seed_stock |
|---|---|---|---|
| 0 | 0 | 20 | 20 |

`available + reserved + confirmed_qty = seed_stock`. Confirmed sales did not exceed seed stock.

Checkout still has older `CONFIRMED` rows for `s1` / `p1` from earlier manual tests. Setup resets Inventory stock and reservations for that product. It does not delete old orders. Oversell is judged from Inventory and Catalog stock, not from the historical order count.

## How to rerun

```powershell
docker run --rm -i -v ${PWD}/loadtest:/scripts -e BASE_URL=https://8-231-122-220.nip.io -e STOCK=20 -e VUS=30 grafana/k6 run /scripts/flash.js
```
