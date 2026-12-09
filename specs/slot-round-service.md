# slot-round-service

A simulation of a slot game round service. A game client places a bet, the service debits a mock operator wallet, runs a seeded math engine, credits any win, and records the round. No real money, no real RNG certification.

Stack: Java 21, Spring Boot 3, PostgreSQL, Kafka, Flyway, Testcontainers, Micrometer.

## Acceptance criteria (one at a time, failing test first)

1. POST /rounds accepts playerId, gameId, bet and an Idempotency-Key header. The same key returns the same result and never debits the wallet twice.
2. A wallet port with debit, credit and rollback, and a mock operator adapter holding player balances. Insufficient funds returns an RFC 7807 problem response and stores no round.
3. A math engine with a seeded RNG: 5 reels, 3 rows, 10 paylines, paytable in config. The same seed always produces the same outcome (unit tested).
4. A round state machine: STARTED, DEBITED, SETTLED, ROLLED_BACK, FAILED. Illegal transitions are rejected.
5. Failure handling: if the engine throws after a debit, roll back the debit. If the win credit fails, retry with backoff, then flag the round for reconciliation. Never credit twice.
6. GET /players/{id}/rounds is paginated, and GET /rounds/{id}/replay reproduces the stored outcome from the stored seed.
7. Responsible gaming limits: a per-player daily loss limit and a session time limit. A bet over a limit is rejected with a clear reason code.
8. Self-exclusion blocks all bets. Lowering a limit takes effect immediately, raising a limit takes effect after a 24 hour cooling period.
9. A settled round is published to Kafka as round.settled using a transactional outbox. A consumer aggregates rounds per game per hour, with a dead letter topic for bad messages.
10. An RTP simulator command runs N spins and prints measured RTP and hit frequency. The README states only numbers the simulator actually measured. Add Micrometer metrics (rounds, wallet latency, failures), health checks and roundId in every log line.

## Out of scope
Real wallet integrations, certification, UI, anything that handles real money.
