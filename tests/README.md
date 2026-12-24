# Automated tests

These tests call the public Gateway. They do not need Java or Maven.

Default target: `https://8-231-122-220.nip.io`

```powershell
powershell -File tests/run.ps1
```

Another Gateway:

```powershell
$env:BASE_URL = "http://localhost:8080"
powershell -File tests/run.ps1
```

## What they check

| Test | Pass |
|---|---|
| Health | `{"status":"UP"}` |
| Reserve without token | `401` |
| Stock 1, two reserves | first `200`, second `409` |
| Same `Idempotency-Key` twice | same order id |
| Payment SUCCESS | order `CONFIRMED` |
| Checkout without `Idempotency-Key` | `400` |
| Payment FAIL | order `FAILED`, stock restored |
| Payment TIMEOUT | order `CANCELLED`, stock restored |

The script exits `1` if any check fails.
