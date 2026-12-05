# Memberships Purchase API

A small Spring Boot REST API for selling gym/studio memberships (unlimited plans and class packs) with **in-memory** storage. Built for the Glofox memberships take-home exercise.

- Java 21, Spring Boot 4, Gradle
- Integer cents for all money, `YYYY-MM-DD` dates, `snake_case` JSON
- No database: all data lives in memory and resets when the app restarts

## Quick start

Requires **Java 21+**.

```bash
./gradlew bootRun    # starts on http://localhost:8080 and logs the seeded plan ids
./gradlew test       # runs the automated tests
```

## Seeded plans

Plans are defined in `config/SeedData.java` and loaded into the store at startup.

| Id | Name | Type | Active | Price (cents) | Credits | Stock |
|----|------|------|--------|---------------|---------|-------|
| `11111111-1111-1111-1111-111111111111` | Monthly Unlimited | `unlimited` | yes | 8000 | none | no limit |
| `22222222-2222-2222-2222-222222222222` | 10-Class Pack | `pack` | yes | 5000 | 10 | no limit |
| `33333333-3333-3333-3333-333333333333` | Launch Promo Pack | `pack` | yes | 2500 | 5 | **5 slots** |
| `44444444-4444-4444-4444-444444444444` | Legacy Plan | `unlimited` | **no** | 6000 | none | cannot be bought |

## API

### `GET /v1/plans`

Lists every seeded plan, including inactive ones. `remaining_slots` is `null` unless the plan has limited stock.

```json
[
  {
    "id": "33333333-3333-3333-3333-333333333333",
    "name": "Launch Promo Pack",
    "type": "pack",
    "active": true,
    "price_cents": 2500,
    "credits": 5,
    "remaining_slots": 5
  }
]
```

### `POST /v1/memberships/purchases`

```http
POST /v1/memberships/purchases
Content-Type: application/json

{
  "member_name": "Alice",
  "plan_id": "11111111-1111-1111-1111-111111111111",
  "start_date": "2026-09-01"
}
```

Returns `201 Created`:

```json
{
  "id": "0b8f6c1e-5d2a-4f7e-9a3b-2c1d4e5f6a7b",
  "member_name": "Alice",
  "plan_id": "11111111-1111-1111-1111-111111111111",
  "plan_name": "Monthly Unlimited",
  "plan_type": "unlimited",
  "credits": null,
  "amount_cents": 8000,
  "status": "active",
  "start_date": "2026-09-01",
  "transaction_id": "..."
}
```

### `GET /v1/memberships/purchases/{id}`

Returns the purchase in the same shape as above, or `404 purchase_not_found`.

### Errors

Every error uses one shape: `{"code": "...", "message": "..."}`.

| Situation | Status | `code` |
|---|---|---|
| Blank name, bad or missing `plan_id`, bad or missing date, malformed JSON | 400 | `invalid_request` |
| Payment declined | 402 | `payment_failed` |
| Unknown plan | 404 | `plan_not_found` |
| Unknown or malformed purchase id | 404 | `purchase_not_found` |
| Member already has an unlimited membership | 409 | `unlimited_already_active` |
| Promo pack sold out | 409 | `sold_out` |
| Inactive plan | 422 | `plan_inactive` |

## Business rules

- An **inactive** plan cannot be purchased.
- A member has **at most one unlimited** membership. A member is identified by `member_name`, ignoring case and surrounding spaces. Members with an unlimited plan can still buy packs.
- The **Launch Promo Pack** has 5 slots. Every successful purchase uses one, and concurrent buyers can never sell more than 5 or push the count below zero.
- If **payment fails**, no purchase is saved and the promo count and the member's unlimited seat are left unchanged.
- The amount charged is the plan's `price_cents`; plan details are copied onto the purchase.

## How a purchase works

```
PurchaseController          checks the request shape (name, UUID, date)
  → PurchaseService         business rules, in this order:
      1. find the plan, reject if unknown or inactive
      2. RESERVE the scarce thing, atomically
           unlimited plan → the member's single "unlimited seat"
           promo pack     → one stock slot
      3. charge the PaymentGateway (no lock held)
      4. save the purchase
      5. if anything failed after step 2, RELEASE the reservation
  → MembershipStore         small atomic operations + storage
```

Reserving before charging means two buyers can never both take the last slot, and a declined card gives the slot straight back. Slots use a compare-and-set loop and the unlimited seat uses an atomic `Set.add`, so there is no lock around the (possibly slow) payment call.

## Project layout

```text
src/main/java/com/glofox/memberships/
├── MembershipsApplication.java        boots the app, logs seeded plans
├── config/SeedData.java               the four seeded plans
├── domain/                            Plan, PlanType, Purchase, PurchaseStatus
├── payment/                           PaymentGateway port + always-succeeding default
├── service/
│   ├── PurchaseService.java           all business rules
│   └── MembershipException.java       domain errors, each with a stable code
├── storage/
│   ├── MembershipStore.java           storage port (atomic reserve/release operations)
│   └── memory/InMemoryMembershipStore.java
└── web/                               controllers, request/response records, error handler

src/test/java/com/glofox/memberships/
├── MembershipsApplicationTests.java   context-load smoke test
├── service/PurchaseServiceTest.java   rules + concurrency, no HTTP
└── web/PurchaseApiTest.java           status codes, error codes, JSON field names
```

Controllers only handle HTTP and input shape. Rules live in the service. The store exposes the atomic primitives a database could provide later (conditional updates and a unique index), so swapping storage is a contained change.

## Tests

- **Service tests** (plain JUnit): inactive or unknown plan, blank name, the one-unlimited rule, promo sell-out, failed payment leaving no trace, reservation released on unexpected gateway errors, and three concurrency tests (100 buyers for 5 slots, 50 same-member unlimited attempts, and a gateway that fails every other payment).
- **API tests** (standalone MockMvc): status codes, error codes, JSON field names, and that a declined payment leaves the promo at 5 slots.

## Trying it by hand

With the app running, in another terminal:

```bash
curl http://localhost:8080/v1/plans

curl -X POST http://localhost:8080/v1/memberships/purchases \
  -H "Content-Type: application/json" \
  -d '{"member_name":"Alice","plan_id":"11111111-1111-1111-1111-111111111111","start_date":"2026-09-01"}'
```

Two helpers are included:

- `requests.http`: ready-made requests for IntelliJ's built-in HTTP client.
- `test-api.sh`: runs every scenario (happy path, validation, one-unlimited rule, promo sell-out, and 20 simultaneous buyers) and prints PASS/FAIL. Restart the app first so the promo is back at 5 slots, then run `bash test-api.sh`.

## Limitations

See `SUBMISSION.md` for assumptions and the full list. The main ones: in-memory storage (data is lost on restart and the guarantees only hold for one running instance), members are identified only by name, no cancel endpoint, no idempotency key for retried purchases, and the provided payment gateway always succeeds, so declines are only exercised in tests.
