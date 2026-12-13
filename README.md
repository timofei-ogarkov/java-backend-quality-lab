# Java Backend Quality Lab

[![CI](https://github.com/YOUR-GITHUB-USER/java-backend-quality-lab/actions/workflows/ci.yml/badge.svg)](https://github.com/YOUR-GITHUB-USER/java-backend-quality-lab/actions/workflows/ci.yml)

A small Spring Boot REST API for reserving warehouse stock, built to show
backend basics **and** QA discipline: 46 automated tests (unit, integration,
concurrency), documented bug reports with fix commits, and manual test cases.

## Problem

Several clients try to reserve the same stock at the same time, and networks
are unreliable, so clients retry. A reservation service must therefore:

- never reserve more units than exist, even when two requests race for the last unit;
- not reserve twice when a client retries the same request;
- reject bad input without changing any data, with clear error codes.

## What it does

| Method | Path | Success | Errors |
|--------|------|---------|--------|
| `POST` | `/api/reservations` body `{"itemId", "qty", "requestKey"}` | `201` new reservation, `200` replay of the same `requestKey` | `400` invalid input, `404` unknown item, `409` not enough stock / key reused with different data |
| `DELETE` | `/api/reservations/{id}` | `200` reservation with `status: RELEASED`, stock returned | `404` unknown id, `409` already released |
| `GET` | `/api/items/{id}` | `200` item with `availableStock` | `404` |
| `GET` | `/api/reservations?itemId=` | `200` list, oldest first | `400` missing `itemId`, `404` unknown item |

Every error has the same JSON shape:

```json
{"code": "INSUFFICIENT_STOCK", "message": "Requested 11 unit(s) of item 4 but only 10 available"}
```

Five synthetic items are loaded at startup from `data.sql`
(stock 100, 250, 40, 10 and 1; item 5 is the "last unit" item).

## Architecture

```
 HTTP (JSON)
     |
     v
+--------------------------+     bean validation (@Valid) -> 400
| controller               |     GlobalExceptionHandler -> {code, message}
|  ReservationController   |
|  ItemController          |
+------------+-------------+
             |
             v
+--------------------------+     @Transactional
| service                  |     1. validate input            -> 400
|  ReservationService      |     2. lock item row (FOR UPDATE) -> 404 if missing
|                          |     3. requestKey seen? -> return original (200)
|                          |     4. qty > stock?     -> 409
|                          |     5. stock -= qty, insert reservation (201)
+------------+-------------+
             |
             v
+--------------------------+
| repository (Spring Data) |  ItemRepository.findByIdForUpdate  (PESSIMISTIC_WRITE)
|                          |  ReservationRepository.findByRequestKey
+------------+-------------+
             |
             v
     H2 in-memory database
     items(id, sku, name, stock)
     reservations(id, item_id, qty, request_key UNIQUE, status, created_at)
```

Packages: `controller`, `service`, `repository`, `model`, `exception`, `config`.

### Key design decisions

**Race for the last unit: pessimistic row lock.**
`reserve` and `release` load the item with `SELECT ... FOR UPDATE`
(`@Lock(PESSIMISTIC_WRITE)`). The second transaction waits until the first
commits, then sees the already decreased stock and gets `409`. I chose this
over optimistic locking (`@Version`) because with optimistic locking the
losers fail with an `OptimisticLockException` and need retry logic just to
find out whether stock is left; under heavy contention for one hot item most
requests would be retried. A row lock keeps the code simple and the result
deterministic. The cost: requests for the **same** item are serialised
(different items do not block each other). I checked that the lock really
matters: with a plain `findById` the 10-thread test lets 5 threads "win"
the single unit.

**Why 409 and not 400 for overdraw.**
`400 Bad Request` means the request is wrong in itself and will never work
(e.g. `qty: 0`). A request for 11 units is perfectly valid; it only
**conflicts with the current state** of the item. The same request could
succeed later, after a release. That is what `409 Conflict` means.

**What `requestKey` does.**
The client generates a unique key per logical order and sends it with every
attempt. If the response is lost and the client retries, the server finds the
key and returns the original reservation with `200` instead of reserving
again. The idempotency check runs **before** the stock check, so a retry
still gets `200` even if stock has run out in the meantime. Reusing a key
with a different item or qty is a client error and returns
`409 REQUEST_KEY_REUSED`. The `UNIQUE` constraint on `request_key` is a
second line of defence.

## Quickstart

Requires **JDK 21**. No other installation: the Maven wrapper downloads Maven
on the first run.

```bash
./mvnw verify            # build + all tests
./mvnw spring-boot:run   # start the API on http://localhost:8080
```

In a second terminal:

```bash
H='Content-Type: application/json'

# 1. Reserve 3 units of item 1 -> 201 Created
curl -i -X POST localhost:8080/api/reservations -H "$H" \
  -d '{"itemId":1,"qty":3,"requestKey":"demo-1"}'

# 2. Same requestKey again -> 200 OK, same id, stock not reduced again
curl -i -X POST localhost:8080/api/reservations -H "$H" \
  -d '{"itemId":1,"qty":3,"requestKey":"demo-1"}'

# 3. Overdraw: item 4 has 10 units -> 409 INSUFFICIENT_STOCK
curl -i -X POST localhost:8080/api/reservations -H "$H" \
  -d '{"itemId":4,"qty":11,"requestKey":"demo-2"}'

# Check stock and list reservations
curl localhost:8080/api/items/1
curl "localhost:8080/api/reservations?itemId=1"

# Release reservation 1 -> 200; release again -> 409 ALREADY_RELEASED
curl -i -X DELETE localhost:8080/api/reservations/1
```

On Windows use `mvnw.cmd` instead of `./mvnw`.

## Tests

```bash
./mvnw verify                                          # all 46 tests
./mvnw test -Dtest=ConcurrentReservationIntegrationTest # only the concurrency tests
```

| Suite | Type | Tests | What it covers |
|-------|------|-------|----------------|
| `unit/ReservationServiceTest` | Unit (JUnit 5 + Mockito, no Spring) | 20 | validation, overdraw → 409, idempotency, double release → 409, stock after a chain of operations |
| `integration/ReservationApiIntegrationTest` | Integration (MockMvc + H2) | 22 | happy path of every endpoint, status codes, JSON error format, "invalid request does not change state" |
| `integration/ConcurrentReservationIntegrationTest` | Concurrency (`ExecutorService` + latch) | 4 | 10 threads on 1 unit → 1 success, 9 × 409, stock 0; 20 threads on 10 units; 10 parallel retries of one `requestKey`; 10 parallel releases |

Test names describe behaviour, e.g.
`reserve_rejectsQtyExceedingAvailableStock_with409`.
The database is reset to seed data before each integration test, so tests do
not depend on order. CI runs `./mvnw verify` on every push and pull request.

QA documentation:

- [`docs/BUGS.md`](docs/BUGS.md): 4 bug reports (3 seeded on the
  [`seeded-bugs`](../../tree/seeded-bugs) branch, 1 found by manual testing),
  each with curl steps, expected vs actual, root cause and fix commit.
- [`docs/MANUAL_TESTS.md`](docs/MANUAL_TESTS.md): 6 manual test cases with results.

## Limitations

- **In-memory H2**: data is lost on restart. A real deployment would use
  PostgreSQL plus a migration tool (Flyway).
- **Row lock per item**: fine for this scale, but a very hot item becomes a
  bottleneck. Alternatives: an atomic `UPDATE items SET stock = stock - ?
  WHERE id = ? AND stock >= ?`, or optimistic locking with retries.
- **requestKey is kept forever**: real systems expire idempotency keys after
  some time (e.g. 24 h).
- **No authentication**, no pagination on the list endpoint, no reservation
  expiry (an `ACTIVE` reservation holds stock until released).
- Concurrency is tested against H2; lock behaviour on other databases should
  be re-verified there.

## AI-assisted workflow

This project was built with AI assistance (Claude) for scaffolding, code and
documentation drafts. The tests, the seeded bugs and their reports, and the
manual test runs were reviewed and re-run by hand; the concurrency test was
also checked against a deliberately broken (lock-free) version to confirm it
actually detects the race.

## License

[MIT](LICENSE)
