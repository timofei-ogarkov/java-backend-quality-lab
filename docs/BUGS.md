# Bug reports

BUG-001 to BUG-003 were **seeded on purpose** on the
[`seeded-bugs`](../../../tree/seeded-bugs) branch to show how the test suite
catches them and how they are reported. That branch is kept in its broken
state: CI is expected to be **red** there. Each bug was then fixed in its own
commit and merged into `main`.

BUG-004 was **not seeded**: it was found while running manual test MT-02.

Severity scale: **Critical** (data corruption / money or stock lost),
**Major** (feature does not work, no workaround), **Minor** (wrong but
harmless), **Trivial** (cosmetic).

| ID | Title | Severity | Status | Introduced | Fixed in `main` |
|----|-------|----------|--------|------------|-----------------|
| BUG-001 | Releasing a reservation twice adds stock twice | Critical | Fixed | `21b956b` | [`42854b8`](../../../commit/42854b8d14a307d68659111c74f4f2148277990c) |
| BUG-002 | Last available unit can never be reserved (off-by-one) | Major | Fixed | `722e5ad` | [`9b3b6f7`](../../../commit/9b3b6f719157258cb9e19333e8e517d5ac79424f) |
| BUG-003 | Idempotency ignores `requestKey`, different orders get merged | Critical | Fixed | `f135e6c` | [`9b10662`](../../../commit/9b10662e1979075ae3791685fbc192a7fcc4ffa1) |
| BUG-004 | Replayed reservation has a different `createdAt` | Minor | Fixed | (original code) | [`6cdc473`](../../../commit/6cdc4733d96f3e8410aa98524456ff7d381cab5c) |

To reproduce BUG-001..003 yourself:

```bash
git checkout seeded-bugs
./mvnw spring-boot:run
# in another terminal:
H='Content-Type: application/json'; U=http://localhost:8080
```

Each block below starts from a **fresh application start**.

---

## BUG-001: Releasing a reservation twice adds stock twice

- **Severity:** Critical (available stock becomes higher than real stock, so the shop can promise goods it does not have)
- **Component:** `ReservationService.release`
- **Environment:** branch `seeded-bugs`, Java 21, H2 in-memory

**Steps to reproduce**

```bash
curl -s -X POST $U/api/reservations -H "$H" -d '{"itemId":3,"qty":5,"requestKey":"bug1-a"}'
curl -s -w ' %{http_code}\n' -X DELETE $U/api/reservations/1
curl -s -w ' %{http_code}\n' -X DELETE $U/api/reservations/1
curl -s $U/api/items/3
```

**Expected:** first DELETE `200`, second DELETE `409 {"code":"ALREADY_RELEASED",...}`; item 3 `availableStock` back to **40**.

**Actual:**

```
{"id":1,...,"status":"RELEASED",...} 200
{"id":1,...,"status":"RELEASED",...} 200
{"id":3,"sku":"SKU-0003","name":"Washer 8 mm","availableStock":45}
```

The second release returns 200 and adds 5 units that never existed (40 → 45).

**Root cause:** the `if (!reservation.isActive())` guard was removed from
`release`, so the method increments stock regardless of the reservation's
status.

**Detected by (automated):**
`ReservationServiceTest.release_twice_isRejectedWith409_andStockIsReturnedOnlyOnce`,
`ReservationApiIntegrationTest.release_twice_returns409AndDoesNotAddStockTwice`,
`ConcurrentReservationIntegrationTest.tenThreadsReleasingSameReservation_exactlyOneSucceeds_andStockIsRestoredOnce`.

**Fix:** [`42854b8`](../../../commit/42854b8d14a307d68659111c74f4f2148277990c): restore the status check and
return `409 ALREADY_RELEASED`. The reservation row is loaded with a
`PESSIMISTIC_WRITE` lock, so two parallel releases cannot both see `ACTIVE`.

---

## BUG-002: Last available unit can never be reserved (off-by-one)

- **Severity:** Major (customers cannot buy the last unit(s); a request for all remaining stock always fails)
- **Component:** `ReservationService.reserve`, stock check
- **Environment:** branch `seeded-bugs`

**Steps to reproduce**

```bash
curl -s $U/api/items/5
curl -s -w ' %{http_code}\n' -X POST $U/api/reservations -H "$H" -d '{"itemId":5,"qty":1,"requestKey":"bug2-a"}'
```

**Expected:** item 5 has `availableStock` 1; reserving 1 unit returns `201`.

**Actual:**

```
{"code":"INSUFFICIENT_STOCK","message":"Requested 1 unit(s) of item 5 but only 1 available"} 409
```

The error message itself shows the contradiction: 1 requested, 1 available, still rejected.

**Root cause:** the condition was `qty >= item.getStock()` instead of
`qty > item.getStock()`. A classic boundary error: the boundary value
`qty == stock` is valid but was treated as overdraw.

**Detected by (automated):**
`ReservationServiceTest.reserve_allowsReservingExactlyAllAvailableStock`,
`ReservationApiIntegrationTest.reserve_allowsQtyEqualToAvailableStock`,
`ConcurrentReservationIntegrationTest.tenThreadsReservingTheLastUnit_exactlyOneSucceeds_nineGet409_stockEndsAtZero`
and 5 other tests that reserve all remaining stock.

**Fix:** [`9b3b6f7`](../../../commit/9b3b6f719157258cb9e19333e8e517d5ac79424f): use `>`.

---

## BUG-003: Idempotency ignores `requestKey`, different orders get merged

- **Severity:** Critical (a second, legitimate order is silently dropped while the client is told it succeeded)
- **Component:** `ReservationService.reserve`, idempotency lookup
- **Environment:** branch `seeded-bugs`

**Steps to reproduce**

```bash
curl -s -w ' %{http_code}\n' -X POST $U/api/reservations -H "$H" -d '{"itemId":1,"qty":2,"requestKey":"order-A"}'
curl -s -w ' %{http_code}\n' -X POST $U/api/reservations -H "$H" -d '{"itemId":1,"qty":2,"requestKey":"order-B"}'
curl -s $U/api/items/1
```

**Expected:** two different reservations, both `201`; second response has
`"requestKey":"order-B"`; item 1 `availableStock` = **96**.

**Actual:**

```
{"id":1,"itemId":1,"qty":2,"requestKey":"order-A","status":"ACTIVE",...} 201
{"id":1,"itemId":1,"qty":2,"requestKey":"order-A","status":"ACTIVE",...} 200
{"id":1,"sku":"SKU-0001","name":"Steel bolt M8","availableStock":98}
```

Order B received order A's reservation and only 2 units were reserved in
total. Retrying `order-A` with a different qty also no longer returns
`409 REQUEST_KEY_REUSED`.

**Root cause:** the lookup was
`findFirstByItemIdAndQtyAndStatus(itemId, qty, ACTIVE)`, i.e. it treated
"same item and same qty" as "same request". Idempotency must be keyed only
by the client-supplied `requestKey`. (The `UNIQUE` constraint on
`request_key` still prevented duplicate rows, which limited the damage but
did not catch this bug.)

**Detected by (automated):**
`ReservationServiceTest.reserve_withSameRequestKey_returnsOriginalReservationAndDoesNotReserveTwice`,
`ReservationServiceTest.reserve_withSameRequestKeyButDifferentPayload_isRejectedWith409`,
`ReservationApiIntegrationTest.reserve_sameRequestKeyDifferentQty_returns409`,
`ConcurrentReservationIntegrationTest.twentyThreadsOnTenUnits_exactlyTenSucceed_andStockNeverGoesNegative`
and 3 others.

**Fix:** [`9b10662`](../../../commit/9b10662e1979075ae3791685fbc192a7fcc4ffa1): look up by `requestKey` only; if the
key exists but item or qty differ, return `409 REQUEST_KEY_REUSED`. Added
regression tests `reserve_withDifferentRequestKeysButSamePayload_createsTwoSeparateReservations`
(unit) and `reserve_differentRequestKeysSamePayload_createsTwoReservations`
(integration).

---

## BUG-004: Replayed reservation has a different `createdAt`

- **Severity:** Minor (no stock is affected, but "return the original reservation" is not literally true; a client comparing responses or caching by body would see two versions)
- **Component:** `ReservationService.reserve`, timestamp
- **Found by:** manual test MT-02 (not seeded)
- **Environment:** `main` before `6cdc473`

**Steps to reproduce**

```bash
curl -s -X POST $U/api/reservations -H "$H" -d '{"itemId":1,"qty":3,"requestKey":"bug4"}'
curl -s -X POST $U/api/reservations -H "$H" -d '{"itemId":1,"qty":3,"requestKey":"bug4"}'
```

**Expected:** both bodies identical.

**Actual:**

```
{"id":1,...,"createdAt":"2026-12-13T22:00:44.580539897Z"}   <- 201
{"id":1,...,"createdAt":"2026-12-13T22:00:44.580540Z"}      <- 200
```

**Root cause:** the 201 response is built from the in-memory entity, which
holds `Instant.now()` with nanoseconds. H2's `TIMESTAMP` stores
microseconds, so the replay, read back from the database, is rounded.

**Fix:** [`6cdc473`](../../../commit/6cdc4733d96f3e8410aa98524456ff7d381cab5c): truncate `createdAt` to microseconds
before saving. Regression test
`ReservationApiIntegrationTest.reserve_replayResponse_isIdenticalToOriginalResponse`
compares the two response bodies byte for byte.
