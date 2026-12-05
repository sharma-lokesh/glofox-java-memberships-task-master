# Submission notes

## Time spent

Approximately 2 to 3 hours.

## Assumptions

- A member is identified by `member_name`, compared case-insensitively after trimming whitespace ("Alice" and " alice " are the same member).
- "Active unlimited" means the member holds an unlimited purchase. Plans have no duration in the seed data, so there is no expiry and no cancel endpoint in this scope; once bought, the unlimited membership stays active.
- Packs have no per-member limit. A member with an unlimited membership may still buy packs.
- `start_date` can be any valid calendar date (past or future); it is stored but does not affect the rules.
- Price charged is always the plan's `price_cents` at purchase time; plan details are snapshotted onto the purchase.

## API / design choices

- **JSON is snake_case**, amounts are integer cents, dates are `YYYY-MM-DD`.
- **Errors** share one shape: `{"code": "...", "message": "..."}`.

  | Situation | Status | code |
  |---|---|---|
  | Bad body / blank name / bad UUID / bad date | 400 | `invalid_request` |
  | Payment declined | 402 | `payment_failed` |
  | Unknown plan or purchase | 404 | `plan_not_found` / `purchase_not_found` |
  | Second unlimited for a member | 409 | `unlimited_already_active` |
  | Promo sold out | 409 | `sold_out` |
  | Inactive plan | 422 | `plan_inactive` |

- **Where rules live:** controllers only validate shape and map to/from JSON. `PurchaseService` owns every business rule. The store exposes small atomic primitives (reserve/release a slot, reserve/release the unlimited seat) that map cleanly to conditional SQL updates and a unique index if this moved to a database.
- **Concurrency / payment failure:** reserve, then charge, then save; release the reservation in a `finally` if anything fails. Slots use a CAS loop (never below zero) and the unlimited seat uses `Set.add`. No lock is held during the payment call, so slow payments do not serialise unrelated purchases. Trade-off: a slot is briefly "held" while its payment is in flight, so a concurrent buyer can see `sold_out` and then a slot reappear if that payment fails. I prefer that to overselling.
- Malformed purchase ids on GET return 404 (a malformed id cannot exist).

## Tests

What I covered and why:

- `PurchaseServiceTest` (plain JUnit, no Spring): inactive/unknown plan, blank name, one-unlimited rule (including name normalisation), promo decrement and sell-out, payment failure leaving no purchase and no inventory change, reservation released on unexpected gateway errors, and three concurrency tests (100 buyers for 5 promo slots, 50 same-member unlimited attempts, and promo purchases with a flaky gateway where inventory must equal 5 minus successes).
- `PurchaseApiTest` (standalone MockMvc): status codes, error codes and JSON field names, the 201 payload, and that a 402 leaves promo slots at 5.

## Verification

- Compiled the project and ran the automated tests locally (build successful).
- Started the service locally and exercised every endpoint by hand: listing plans, buying each plan type, fetching a purchase, and the error cases (unknown plan, inactive plan, bad date, blank name, second unlimited, promo sell-out).

## Known gaps / what I would do next

**Scope I left out**
- No cancel endpoint (it would need to release the unlimited seat or restore the promo slot), no pagination, and no way to list a member's purchases.
- Unlimited memberships never expire, because the seed data has no duration.

**Payments**
- No idempotency key: a client that retries a timed-out POST could be charged twice for a pack. Unlimited and promo have natural protection, packs do not.
- The gateway call has no timeout or retry, so a slow gateway holds a request thread and its reservation for as long as it hangs.
- A decline and a gateway outage are both reported as 402; they should be told apart (for example 402 vs 502/503).
- A crash between charging and saving would leave a charge with no purchase; a real system needs an outbox, reconciliation, or an idempotent gateway call.
- The provided gateway always succeeds, so declines are only exercised in tests with a stub, not through the running service.

**Data model and storage**
- A member is just the `member_name` string, so two different people with the same name would collide, and there is no authentication or member entity. A real system would use a member id.
- Storage is in memory: everything is lost on restart, and the atomic reservations only protect a single running instance. Several instances would need a database with conditional updates and a unique index.
- Money is integer cents with no currency field.

**API hardening**
- No length limit on `member_name`, and `start_date` accepts any valid date (including far past or far future).
- Only domain errors and unreadable JSON use the `{code, message}` shape. Other framework errors (wrong HTTP method, unsupported content type) and unexpected exceptions still return Spring's default error body, so I would add a catch-all handler.
- No logging, metrics, or request tracing around purchases.

**Testing**
- The HTTP tests use a standalone MockMvc, so they check the controller contract but not full Spring wiring or the real JSON configuration; that was covered by my manual run, not an automated integration test.
- The concurrency tests prove no overselling in practice, but a passing run is evidence, not proof; they would not catch every possible interleaving.

## AI tools used (optional)

- Claude was used to draft the implementation and tests; I reviewed and own the design above.
