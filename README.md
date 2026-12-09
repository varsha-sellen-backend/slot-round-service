# slot-round-service

A small simulation of a slot game round service, built to learn the domain. A game client places a bet,
the service debits a mock operator wallet, runs a seeded math engine, credits any win and records the round.

**No real money, no certified RNG, no real wallet integration.** See `specs/slot-round-service.md`.

Stack: Java 21, Spring Boot 3.5, PostgreSQL 16, Kafka, Flyway, Testcontainers, Micrometer.

## Run it

```bash
./mvnw test                       # needs Docker: Testcontainers starts PostgreSQL and Kafka
docker compose up -d              # local PostgreSQL and Kafka
./mvnw spring-boot:run
```

```bash
curl -s -X POST localhost:8080/rounds \
  -H 'Content-Type: application/json' -H 'Idempotency-Key: 6f1c0a1e' \
  -d '{"playerId":"alice","gameId":"fruits","bet":100}'
```

Amounts are integer minor units (cents). A bet must be a multiple of the 10 paylines.

## Endpoints

| Method | Path | Purpose |
|---|---|---|
| POST | `/rounds` | Play a round. `Idempotency-Key` header required. |
| GET | `/players/{id}/rounds?page=&size=` | Round history, newest first, size up to 100. |
| GET | `/rounds/{id}/replay` | Re-runs the engine from the stored seed and compares. |
| GET, PUT | `/players/{id}/limits` | Daily loss and session time limits. |
| POST | `/players/{id}/self-exclusion` | Self-exclude for N days. |
| GET, POST | `/admin/reconciliation[/{roundId}]` | Rounds whose money movement is unconfirmed. |
| GET, PUT | `/mock-operator/players/{id}/balance` | Mock wallet balance (simulation only). |
| GET | `/actuator/health`, `/actuator/prometheus` | Health and metrics. |

Business rejections are RFC 7807 problem responses: `402 insufficient-funds`,
`403 responsible-gaming-limit` (with `reasonCode` `DAILY_LOSS_LIMIT_REACHED`, `SESSION_TIME_LIMIT_REACHED`
or `SELF_EXCLUDED`), `409 request-in-progress`, `422 idempotency-key-reused`, `503 wallet-unavailable`.

## Round lifecycle

```
STARTED ──debit ok──▶ DEBITED ──credit ok──▶ SETTLED ──▶ outbox ──▶ Kafka round.settled
   │                     │
   │ debit unknown       │ engine failed
   ▼ (debit cancelled)   ▼ (debit rolled back)
 FAILED              ROLLED_BACK
```

Insufficient funds and responsible gaming refusals store no round. Their answer is still stored against
the Idempotency-Key, so a retry gets the same answer.

## How money stays safe

- **One debit per key.** The key is claimed with `INSERT ... ON CONFLICT DO NOTHING` before any wallet call.
- **Wallet references come from the round id** (`debit:<id>`, `credit:<id>`). The operator treats a repeated
  reference as the same transaction, so retries cannot move money twice.
- **Engine fails after debit:** the debit is rolled back and the round ends ROLLED_BACK.
- **Debit result unknown** (the operator may have taken the money and the reply was lost): the debit is
  cancelled by reference, which also makes the operator refuse it if it arrives late. The round ends FAILED.
- **Credit fails:** retried with exponential backoff using the same reference. If it still fails, the round
  stays DEBITED, is flagged for reconciliation and the client gets `202` with `reconciliationPending: true`.
  The outcome is stored before the first credit attempt, so reconciliation pays exactly the stored win.
- **Settled rounds reach Kafka** through a transactional outbox. The consumer de-duplicates by event id, and
  messages it can never process go to `round.settled.DLT`.
- **Limits are race-free.** The limit check and the round insert share one transaction under a per-player
  row lock, so parallel bets cannot slip under a loss limit.

## Responsible gaming

- Daily loss limit per UTC day. A bet is refused if it could take today's net loss over the limit;
  rounds that have not settled count as lost.
- Session time limit. A session starts at the first bet and ends after 30 minutes with no bets.
- Self-exclusion blocks every bet. It can be extended, never shortened.
- Lowering a limit applies at once and cancels any pending raise. Raising one waits 24 hours.

## Math engine and measured RTP

5 reels, 3 rows, 10 paylines, left-to-right pays for 3, 4 or 5 of a kind. Reels, paylines and pays live in
`src/main/resources/paytable.yml`. The RNG is SplitMix64, implemented in the repo and pinned to its reference
output by a test, so a stored seed replays the same on any JVM.

The paytable was not designed to a target RTP. These are the only RTP figures for it, exactly as printed by
the simulator on 9 December 2026:

```
$ ./mvnw -q exec:java -Dexec.args="1000000 42"
paytable        v1
spins           1,000,000 (master seed 42, bet 100)
total bet       100,000,000
total win       96,529,150
measured RTP    96.5292% (95% CI +/- 0.6796%)
hit frequency   26.1544% (1 in 3.82)
max win         40,180 (402x bet)

$ ./mvnw -q exec:java -Dexec.args="10000000 7"
paytable        v1
spins           10,000,000 (master seed 7, bet 100)
total bet       1,000,000,000
total win       970,068,130
measured RTP    97.0068% (95% CI +/- 0.2194%)
hit frequency   26.1042% (1 in 3.83)
max win         40,180 (402x bet)
```

The two runs differ by about half a percentage point. That is sampling noise on a high-variance game, which
is why the simulator prints a confidence interval. Re-run it after any paytable change and replace this section.

## Observability

- `slot.rounds{outcome}`, `slot.failures{type}`, `slot.wallet.latency{operation,result}` (timer with histogram).
- `/actuator/health` includes a `rounds` component with the number of rounds awaiting reconciliation and
  unpublished outbox rows. Above `slot.health.reconciliation-threshold` it reports `OUT_OF_SERVICE`.
- Every log line has `[roundId=...]` via the MDC (empty outside a round).

## Repository

- `CLAUDE.md`: the rules the AI assistant worked under.
- `PLAN.md`: the plan written before any code, with the open questions and the defaults chosen.
- `AI_WORKFLOW.md`: one line per criterion on what was asked, what was produced and what I changed.
- One commit per acceptance criterion.
