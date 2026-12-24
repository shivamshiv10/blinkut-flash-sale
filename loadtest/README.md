# Load test

k6 script for the public Gateway.

The script is configurable:

| Env | Default | Meaning |
|---|---|---|
| `BASE_URL` | `https://8-231-122-220.nip.io` | Gateway URL |
| `STOCK` | `20` | Units seeded for `s1` / `p1` |
| `VUS` | `30` | Concurrent users. Each user reserves once |
| `STORE_ID` | `s1` | Store |
| `PRODUCT_ID` | `p1` | Product |

Sold-out `409` is a business result, not a script error.

## Run with Docker

From the repo root:

```powershell
docker run --rm -i -v ${PWD}/loadtest:/scripts -e BASE_URL=https://8-231-122-220.nip.io -e STOCK=20 -e VUS=30 grafana/k6 run /scripts/flash.js
```

Local Gateway:

```powershell
docker run --rm -i -v ${PWD}/loadtest:/scripts -e BASE_URL=http://host.docker.internal:8080 -e STOCK=20 -e VUS=30 grafana/k6 run /scripts/flash.js
```

The live VM is small. Start with `STOCK=20` and `VUS=30`. Do not run a huge spike against the live server.

## Pass checks

- Unexpected error rate `0`
- Catalog `confirmed_qty <= seed`
- Catalog `available >= 0`
- `available + reserved + confirmed_qty = seed`
- Oversell `0`
