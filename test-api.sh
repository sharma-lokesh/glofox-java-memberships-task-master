#!/usr/bin/env bash
#
# Manual API test script for the memberships service.
#
# Usage:
#   1. Start the app (fresh start, so promo slots are back to 5).
#   2. In another terminal:   bash test-api.sh
#
# Options:
#   BASE_URL=http://localhost:8081 bash test-api.sh    (different port)
#   bash test-api.sh --force                           (skip the "fresh state" check)
#
# Needs only bash and curl (both ship with macOS). No python or jq needed.

BASE="${BASE_URL:-http://localhost:8080}"
PLANS="$BASE/v1/plans"
PURCHASES="$BASE/v1/memberships/purchases"

UNLIMITED="11111111-1111-1111-1111-111111111111"
PACK="22222222-2222-2222-2222-222222222222"
PROMO="33333333-3333-3333-3333-333333333333"
LEGACY="44444444-4444-4444-4444-444444444444"
UNKNOWN="99999999-9999-9999-9999-999999999999"

RUN="$(date +%s)"          # makes member names unique per run
PASS=0
FAIL=0
STATUS=""
BODY=""

bold()  { printf '\033[1m%s\033[0m\n' "$1"; }
green() { printf '\033[32m%s\033[0m' "$1"; }
red()   { printf '\033[31m%s\033[0m' "$1"; }

pretty() {
  # Dependency-free JSON pretty-printer (awk ships with macOS).
  [ -z "$1" ] && return
  printf '%s' "$1" | awk '
    function pad(n,   r, k) { r = ""; for (k = 0; k < n; k++) r = r "  "; return r }
    {
      s = $0; out = "    "; ind = 0; instr = 0; esc = 0
      for (i = 1; i <= length(s); i++) {
        c = substr(s, i, 1)
        if (instr) {
          out = out c
          if (esc) esc = 0
          else if (c == "\\") esc = 1
          else if (c == "\"") instr = 0
          continue
        }
        if (c == "\"") { instr = 1; out = out c }
        else if (c == "{" || c == "[") { ind++; out = out c "\n    " pad(ind) }
        else if (c == "}" || c == "]") { ind--; out = out "\n    " pad(ind) c }
        else if (c == ",") { out = out c "\n    " pad(ind) }
        else if (c == ":") { out = out ": " }
        else if (c == " " || c == "\t") { }
        else out = out c
      }
      print out
    }'
}

record() {
  # record <ok 0/1> <message>
  if [ "$1" = "1" ]; then
    PASS=$((PASS + 1)); printf '  '; green "PASS"; printf '  %s\n' "$2"
  else
    FAIL=$((FAIL + 1)); printf '  '; red "FAIL"; printf '  %s\n' "$2"
  fi
}

# call <label> <METHOD> <url> <json body or ""> <expected status> [expected error code]
# Use the body "__EMPTY__" to send a POST with an empty body.
call() {
  local label="$1" method="$2" url="$3" body="$4" expect="$5" code="$6"
  local out

  printf '\n'; bold "$label"
  printf '  request : %s %s\n' "$method" "${url#$BASE}"
  if [ -n "$body" ] && [ "$body" != "__EMPTY__" ]; then
    printf '  body    : %s\n' "$body"
  fi

  if [ "$body" = "__EMPTY__" ]; then
    out=$(curl -s -w $'\n%{http_code}' -X "$method" -H 'Content-Type: application/json' -d '' "$url")
  elif [ -n "$body" ]; then
    out=$(curl -s -w $'\n%{http_code}' -X "$method" -H 'Content-Type: application/json' -d "$body" "$url")
  else
    out=$(curl -s -w $'\n%{http_code}' -X "$method" "$url")
  fi

  STATUS="${out##*$'\n'}"
  BODY="${out%$'\n'*}"

  printf '  expected: %s' "$expect"
  [ -n "$code" ] && printf ' (code: %s)' "$code"
  printf '\n  actual  : %s\n' "$STATUS"
  pretty "$BODY"

  local ok=1
  [ "$STATUS" = "$expect" ] || ok=0
  if [ -n "$code" ]; then
    case "$BODY" in *"\"code\":\"$code\""*) ;; *) ok=0 ;; esac
  fi
  record "$ok" "$label"
}

# check <label> <expected> <actual>
check() {
  printf '\n'; bold "$1"
  printf '  expected: %s\n  actual  : %s\n' "$2" "$3"
  if [ "$2" = "$3" ]; then record 1 "$1"; else record 0 "$1"; fi
}

promo_remaining() {
  curl -s "$PLANS" | grep -o '"remaining_slots":[0-9][0-9]*' | grep -o '[0-9]*$' | head -1
}

buy() { # buy <member> <plan id> <date>
  printf '{"member_name": "%s", "plan_id": "%s", "start_date": "%s"}' "$1" "$2" "$3"
}

# ---------------------------------------------------------------- sanity
bold "Memberships API manual tests  ($BASE)"
if ! curl -s -o /dev/null "$PLANS"; then
  red "Cannot reach $PLANS. Is the app running?"; printf '\n'; exit 1
fi
if [ "$(promo_remaining)" != "5" ] && [ "$1" != "--force" ]; then
  red "Promo pack is not at 5 slots, so the app was not freshly started."; printf '\n'
  echo "Restart the app and run again (or use --force to run anyway; some checks will fail)."
  exit 1
fi

# ---------------------------------------------------------------- Part 1
printf '\n'; bold "=== PART 1: plans and lookups ==="

call "1. List plans (4 plans, promo has 5 slots, legacy is inactive)" GET "$PLANS" "" 200

call "2. Buy 10-Class Pack (amount_cents 5000, credits 10)" \
  POST "$PURCHASES" "$(buy "Alice-$RUN" "$PACK" 2026-09-01)" 201
PURCHASE_ID="$(printf '%s' "$BODY" | sed -n 's/.*"id":"\([^"]*\)".*/\1/p')"

if [ -n "$PURCHASE_ID" ]; then
  call "3. Fetch that purchase (same data as step 2)" GET "$PURCHASES/$PURCHASE_ID" "" 200
else
  record 0 "3. Fetch purchase (could not read the id from step 2)"
fi

call "4a. Unknown purchase id" GET "$PURCHASES/$UNKNOWN" "" 404 purchase_not_found
call "4b. Malformed purchase id" GET "$PURCHASES/not-a-uuid" "" 404 purchase_not_found

# ---------------------------------------------------------------- Part 2
printf '\n'; bold "=== PART 2: one unlimited membership per member ==="

ALICE="Alice-U-$RUN"
call "5. Alice buys Unlimited (amount_cents 8000)" \
  POST "$PURCHASES" "$(buy "$ALICE" "$UNLIMITED" 2026-09-01)" 201
call "6a. Alice buys Unlimited again" \
  POST "$PURCHASES" "$(buy "$ALICE" "$UNLIMITED" 2026-09-01)" 409 unlimited_already_active
call "6b. Same name, different case and spaces" \
  POST "$PURCHASES" "$(buy "  $(printf '%s' "$ALICE" | tr '[:lower:]' '[:upper:]') " "$UNLIMITED" 2026-09-01)" 409 unlimited_already_active
call "7. A different member can buy Unlimited" \
  POST "$PURCHASES" "$(buy "Bob-$RUN" "$UNLIMITED" 2026-09-01)" 201
call "8. Alice (has Unlimited) can still buy a pack" \
  POST "$PURCHASES" "$(buy "$ALICE" "$PACK" 2026-10-01)" 201

# ---------------------------------------------------------------- Part 3
printf '\n'; bold "=== PART 3: plan rules and validation ==="

call "9. Inactive plan" \
  POST "$PURCHASES" "$(buy "Carol-$RUN" "$LEGACY" 2026-09-01)" 422 plan_inactive
call "10. Unknown plan" \
  POST "$PURCHASES" "$(buy "Carol-$RUN" "$UNKNOWN" 2026-09-01)" 404 plan_not_found
call "11a. Blank name" \
  POST "$PURCHASES" "$(buy "" "$PACK" 2026-09-01)" 400 invalid_request
call "11b. Spaces-only name" \
  POST "$PURCHASES" "$(buy "   " "$PACK" 2026-09-01)" 400 invalid_request
call "11c. Missing member_name" \
  POST "$PURCHASES" "{\"plan_id\": \"$PACK\", \"start_date\": \"2026-09-01\"}" 400 invalid_request
call "11d. Missing plan_id" \
  POST "$PURCHASES" '{"member_name": "Dave", "start_date": "2026-09-01"}' 400 invalid_request
call "11e. plan_id is not a UUID" \
  POST "$PURCHASES" "$(buy Dave abc 2026-09-01)" 400 invalid_request
call "11f. Missing start_date" \
  POST "$PURCHASES" "{\"member_name\": \"Dave\", \"plan_id\": \"$PACK\"}" 400 invalid_request
call "11g. Impossible date (Feb 30)" \
  POST "$PURCHASES" "$(buy Dave "$PACK" 2026-02-30)" 400 invalid_request
call "11h. Wrong date format" \
  POST "$PURCHASES" "$(buy Dave "$PACK" 01/09/2026)" 400 invalid_request
call "11i. Broken JSON" \
  POST "$PURCHASES" '{ not json' 400 invalid_request
call "11j. Empty body" \
  POST "$PURCHASES" "__EMPTY__" 400 invalid_request

check "11k. Promo slots untouched by all the failed requests above" 5 "$(promo_remaining)"

# ---------------------------------------------------------------- Part 4
printf '\n'; bold "=== PART 4: promo limit and concurrency ==="

call "12a. First promo buyer (amount_cents 2500)" \
  POST "$PURCHASES" "$(buy "promo1-$RUN" "$PROMO" 2026-09-01)" 201
check "12b. Promo slots decreased by one" 4 "$(promo_remaining)"

printf '\n'; bold "12c. 20 simultaneous buyers for the 4 remaining promo slots"
RESULTS="$(seq 1 20 | xargs -P 20 -I __N__ curl -s -o /dev/null -w '%{http_code}\n' \
  -X POST "$PURCHASES" -H 'Content-Type: application/json' \
  -d "{\"member_name\":\"racer__N__-$RUN\",\"plan_id\":\"$PROMO\",\"start_date\":\"2026-09-01\"}" \
  | sort | uniq -c)"
printf '%s\n' "$RESULTS" | sed 's/^/    /'
check "12c. exactly 4 succeeded (201)" 4 "$(printf '%s\n' "$RESULTS" | awk '$2==201{print $1}' | head -1)"
check "12d. the other 16 got sold_out (409)" 16 "$(printf '%s\n' "$RESULTS" | awk '$2==409{print $1}' | head -1)"
check "12e. promo slots are exactly 0, never negative" 0 "$(promo_remaining)"

call "12f. One more buyer after sell-out" \
  POST "$PURCHASES" "$(buy "promo-late-$RUN" "$PROMO" 2026-09-01)" 409 sold_out

printf '\n'; bold "13. 20 simultaneous Unlimited purchases for the SAME member"
RESULTS="$(seq 1 20 | xargs -P 20 -I __N__ curl -s -o /dev/null -w '%{http_code}\n' \
  -X POST "$PURCHASES" -H 'Content-Type: application/json' \
  -d "{\"member_name\":\"Zed-$RUN\",\"plan_id\":\"$UNLIMITED\",\"start_date\":\"2026-09-01\"}" \
  | sort | uniq -c)"
printf '%s\n' "$RESULTS" | sed 's/^/    /'
check "13a. exactly 1 succeeded (201)" 1 "$(printf '%s\n' "$RESULTS" | awk '$2==201{print $1}' | head -1)"
check "13b. the other 19 got unlimited_already_active (409)" 19 "$(printf '%s\n' "$RESULTS" | awk '$2==409{print $1}' | head -1)"

# ---------------------------------------------------------------- Part 5
printf '\n'; bold "=== PART 5: framework-level response (informational) ==="
call "14. Wrong HTTP method (Spring's default error body, not {code, message})" DELETE "$PLANS" "" 405

# ---------------------------------------------------------------- summary
printf '\n'; bold "=== SUMMARY ==="
printf '  passed: %s   failed: %s\n' "$PASS" "$FAIL"

cat <<'EOF'

NOT COVERED HERE (needs a code change, so do it by hand):
  Payment failure. The provided gateway always succeeds. To see a decline:
    1. In AlwaysSucceedingPaymentGateway.charge(...), throw
       new PaymentGateway.PaymentFailedException("declined") as the first line.
    2. Restart the app, then buy the promo pack      -> expect 402 payment_failed
    3. GET /v1/plans                                  -> promo still shows 5 slots
    4. Buy Unlimited for a new member                 -> expect 402 payment_failed
    5. REVERT the change, restart, buy Unlimited for
       the same member again                          -> expect 201 (not blocked)
EOF

[ "$FAIL" -eq 0 ]
