# Manual test cases

Exploratory checks of the running API with `curl`, complementing the automated
suite. Each case starts from a **fresh application start** (seed data from
`data.sql`), because the database is in-memory.

**Setup**

```bash
./mvnw spring-boot:run          # in one terminal, wait for "Started QualityLabApplication"
H='Content-Type: application/json'
U=http://localhost:8080
```

Seed stock: item 1 = 100, item 2 = 250, item 3 = 40, item 4 = 10, item 5 = 1.

| ID | Title | Priority | Last run | Result |
|----|-------|----------|----------|--------|
| MT-01 | Reserve stock (happy path) | High | 2026-12-13, `6cdc473` | Pass |
| MT-02 | Retry with the same `requestKey` is idempotent | High | 2026-12-13, `6cdc473` | Pass |
| MT-03 | Overdraw is rejected and nothing changes | High | 2026-12-13, `6cdc473` | Pass |
| MT-04 | Invalid input is rejected with 400 and nothing changes | Medium | 2026-12-13, `6cdc473` | Pass |
| MT-05 | Release returns stock exactly once | High | 2026-12-13, `6cdc473` | Pass |
| MT-06 | Unknown ids return 404 on every endpoint | Medium | 2026-12-13, `6cdc473` | Pass |

---

## MT-01 Reserve stock (happy path)

**Precondition:** item 1 has `availableStock` 100.

| # | Step | Expected |
|---|------|----------|
| 1 | `curl -s $U/api/items/1` | 200, `"availableStock":100` |
| 2 | `curl -s -i -X POST $U/api/reservations -H "$H" -d '{"itemId":1,"qty":3,"requestKey":"mt-01"}'` | `201`, header `Location: /api/reservations/1`, body has `"status":"ACTIVE"`, `"qty":3` |
| 3 | `curl -s $U/api/items/1` | `"availableStock":97` |

**Actual:** as expected. **Result:** Pass

## MT-02 Retry with the same `requestKey` is idempotent

**Precondition:** MT-01 done (reservation 1 exists with key `mt-01`).

| # | Step | Expected |
|---|------|----------|
| 1 | Repeat the exact POST from MT-01 step 2 with `-w ' %{http_code}'` | `200`, **same** `id` (1) and **byte-identical** body to the first response |
| 2 | `curl -s $U/api/items/1` | still `"availableStock":97` (not 94) |
| 3 | `curl -s "$U/api/reservations?itemId=1"` | array with exactly one reservation |

**Actual:** as expected. **Result:** Pass
_Note: an earlier run of this case found BUG-004 (createdAt differed between the 201 and the 200 response)._

## MT-03 Overdraw is rejected and nothing changes

**Precondition:** item 4 has `availableStock` 10.

| # | Step | Expected |
|---|------|----------|
| 1 | `curl -s -w ' %{http_code}' -X POST $U/api/reservations -H "$H" -d '{"itemId":4,"qty":11,"requestKey":"mt-03"}'` | `409`, `{"code":"INSUFFICIENT_STOCK","message":"Requested 11 unit(s) of item 4 but only 10 available"}` |
| 2 | `curl -s $U/api/items/4` | still `"availableStock":10` |
| 3 | `curl -s -w ' %{http_code}' -X POST $U/api/reservations -H "$H" -d '{"itemId":4,"qty":10,"requestKey":"mt-03b"}'` | `201` (boundary: exactly all stock is allowed) |

**Actual:** as expected. **Result:** Pass

## MT-04 Invalid input is rejected with 400 and nothing changes

**Precondition:** item 2 has `availableStock` 250.

| # | Step | Expected |
|---|------|----------|
| 1 | POST `{"itemId":2,"qty":0,"requestKey":"mt-04"}` | `400`, `{"code":"VALIDATION_FAILED","message":"qty: must be greater than or equal to 1"}` |
| 2 | POST `{}` | `400`, message lists `itemId`, `qty` and `requestKey` |
| 3 | POST a truncated body `{"itemId":2,` | `400`, `"code":"MALFORMED_REQUEST"` |
| 4 | `curl -s $U/api/items/2` | still `"availableStock":250` |

**Actual:** as expected. **Result:** Pass

## MT-05 Release returns stock exactly once

**Precondition:** item 3 has `availableStock` 40.

| # | Step | Expected |
|---|------|----------|
| 1 | POST `{"itemId":3,"qty":15,"requestKey":"mt-05"}`, note the returned `id` | `201` |
| 2 | `curl -s $U/api/items/3` | `"availableStock":25` |
| 3 | `curl -s -w ' %{http_code}' -X DELETE $U/api/reservations/<id>` | `200`, `"status":"RELEASED"` |
| 4 | Repeat step 3 | `409`, `{"code":"ALREADY_RELEASED", ...}` |
| 5 | `curl -s $U/api/items/3` | `"availableStock":40` (not 55) |

**Actual:** as expected. **Result:** Pass

## MT-06 Unknown ids return 404 on every endpoint

| # | Step | Expected |
|---|------|----------|
| 1 | `curl -s -w ' %{http_code}' $U/api/items/999` | `404`, `"code":"ITEM_NOT_FOUND"` |
| 2 | POST `{"itemId":999,"qty":1,"requestKey":"mt-06"}` | `404`, `"code":"ITEM_NOT_FOUND"` |
| 3 | `curl -s -w ' %{http_code}' "$U/api/reservations?itemId=999"` | `404`, `"code":"ITEM_NOT_FOUND"` |
| 4 | `curl -s -w ' %{http_code}' -X DELETE $U/api/reservations/999` | `404`, `"code":"RESERVATION_NOT_FOUND"` |

**Actual:** as expected. **Result:** Pass
