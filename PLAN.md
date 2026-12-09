# Plan: slot-round-service

Answer to the planning prompt in the README of this repo. Written before any code.

## 1. Packages and main classes

`com.slotsim`
- `SlotRoundServiceApplication`: Spring Boot entry point.
- `ClockConfig`: one `Clock` bean so time rules (limits, cooling, sessions) are testable.

`com.slotsim.round` (the core use case)
- `RoundController`: `POST /rounds`, `GET /rounds/{id}/replay`, `GET /players/{id}/rounds`.
- `RoundService`: orchestrates one round: idempotency claim, RG check, debit, spin, credit, settle.
- `RoundState`: enum plus the legal transition table.
- `Round`: immutable record of a round row.
- `RoundRepository`: JDBC access, state changes are compare-and-set (`WHERE state = :expected`).
- `IdempotencyRepository`: claims `(playerId, key)` and stores the final response.
- `RoundProblems`: RFC 7807 problem responses for every business rejection.

`com.slotsim.wallet` (port and adapter)
- `WalletPort`: `debit`, `credit`, `rollback`, each with a caller-supplied transaction reference.
- `MockOperatorWallet`: in-memory operator wallet, idempotent on the transaction reference, with fault injection for tests.
- `InsufficientFundsException`, `WalletUnavailableException`.

`com.slotsim.engine` (pure Java, no Spring inside the maths)
- `SplitMix64`: explicit seeded PRNG, so a replay never depends on the JDK's `Random`.
- `Paytable` / `PaytableLoader`: reels, paylines and pays from `paytable.yml`.
- `MathEngine`: `spin(seed, bet)` returns a `SpinOutcome` (grid, line wins, total win).

`com.slotsim.settlement`
- `CreditRetrier`: retries a credit with exponential backoff using the same transaction reference.
- `ReconciliationService`: lists and re-drives rounds flagged for reconciliation.

`com.slotsim.rg` (responsible gaming)
- `LimitsController`: `PUT /players/{id}/limits`, `POST /players/{id}/self-exclusion`.
- `ResponsibleGamingService`: evaluates a bet and returns allow or a reason code.
- `LimitsRepository`, `SessionRepository`.

`com.slotsim.outbox` and `com.slotsim.analytics`
- `OutboxRepository`, `OutboxRelay`: polls unpublished rows and sends `round.settled` to Kafka.
- `RoundSettledConsumer`: aggregates per game per hour, bad messages go to `round.settled.DLT`.

`com.slotsim.sim`
- `RtpSimulator`: plain `main`, runs N spins on the real engine and prints measured RTP and hit frequency.

`com.slotsim.observability`
- `RoundMetrics`: Micrometer counters and timers. `WalletHealthIndicator`. MDC key `roundId` in the log pattern.

## 2. Tables

- `rounds`: id, player_id, game_id, bet_minor, win_minor, state, seed, outcome (jsonb), paytable_version, needs_reconciliation, reconciliation_reason, created_at, updated_at.
- `idempotency_keys`: player_id + idem_key (PK), request_hash, round_id, status (IN_PROGRESS / COMPLETED), http_status, response_body, created_at.
- `round_transitions`: round_id, from_state, to_state, at. Audit trail for every state change.
- `player_limits`: player_id, daily_loss_limit_minor, session_time_limit_seconds, self_excluded_until.
- `pending_limit_changes`: player_id, limit_type, new_value, requested_at, effective_at.
- `player_sessions`: player_id, started_at, last_activity_at.
- `outbox_events`: id, aggregate_id, event_type, payload (jsonb), created_at, published_at, attempts.
- `game_hourly_stats`: game_id, hour_start, rounds, total_bet_minor, total_win_minor.
- `processed_events`: event_id. Makes the consumer idempotent under at-least-once delivery.

The mock operator wallet keeps its balances in memory on purpose: it stands in for a system we do not own.

## 3. Order

1 → 2 → 3 → 4 → 5 → 6 → 7 → 8 → 9 → 10.

- 1 first because it brings up the HTTP, Flyway and Testcontainers skeleton, and idempotency shapes every later write. It uses a minimal wallet port and a zero-win engine so it can stand alone.
- 2 next so the money path is real before any maths.
- 3 and 4 are pure logic and fast to test. 4 has to exist before 5, because failure handling is expressed as transitions.
- 5 is the hard part and rests on 1, 2 and 4.
- 6 needs stored seeds from 3.
- 7 then 8: 8 changes how 7's limits take effect.
- 9 needs SETTLED rounds to exist. 10 measures and instruments what is already built.

## 4. Design risks

**Idempotency.** Two identical requests can arrive at the same time. The claim is an `INSERT ... ON CONFLICT DO NOTHING` on `(player_id, idem_key)` before any wallet call. The loser reads the row: COMPLETED returns the stored response, IN_PROGRESS returns 409, a different request body with the same key returns 422. The wallet calls also carry `debit:<roundId>`, so even a bug above the wallet cannot debit twice.

**Outbox.** Publishing to Kafka inside the DB transaction is impossible, and publishing after commit can be lost. The SETTLED transition and the outbox row are written in one transaction. A relay publishes and then marks the row published, which is at-least-once, so the consumer de-duplicates by event id in the same transaction as the aggregate update.

**Wallet failure.** The wallet is outside our transaction. The round is written as STARTED before the debit, so a crash never leaves money moved with no record. If the engine fails after a debit, `rollback(debit:<roundId>)` and ROLLED_BACK. If the credit fails, retry with backoff using `credit:<roundId>`; the wallet treats a repeated reference as the same transaction, so an ambiguous failure (credited but the response was lost) cannot pay twice. After the last retry the round stays DEBITED with `needs_reconciliation = true` and the outcome already stored, so reconciliation pays exactly the stored win.

## 5. Questions (with the default I will use unless told otherwise)

1. Insufficient funds stores no round. Should the idempotency key still remember the 402, so a retry gets the same answer? Default: yes.
2. What does FAILED mean, given that insufficient funds stores nothing? Default: the wallet rejected or was unreachable on debit, and nothing was taken.
3. Bets in minor units of one currency? Default: yes, EUR cents, and a bet must be a multiple of the 10 paylines.
4. "Daily" in which time zone, and does a pending round count as a loss? Default: UTC day, and a bet counts as lost until it settles (the conservative choice).
5. What is a session, since there is no login? Default: it starts at the first bet and ends after 30 minutes without a bet.
6. Can self-exclusion be shortened or lifted? Default: no, it can only be extended.
7. Who chooses the seed? Default: the server, with `SecureRandom`, stored on the round. The client never sees it before the spin.
8. Should replay refuse if the paytable changed since the round? Default: yes, each round stores the paytable version.

## Status

All ten criteria are implemented, one commit each. The defaults above were used for every question; none had
been answered when the code was written, so each is a decision to revisit.

Two deviations from the plan:
- Limit changes needed a `LimitsService` and `PendingChangeRepository` in `rg`, and the self-exclusion endpoint
  lives on `LimitsController`.
- Metrics wrap the wallet in `MeteredWallet` (the `WalletPort` the service sees) rather than timing inside
  `RoundService`, so every wallet call is timed in one place.
