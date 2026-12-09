# AI workflow log

One line per criterion: what I asked, what Claude produced, what I changed or rejected and why.

- C1. Asked: idempotent POST /rounds. Claude: DB-claimed Idempotency-Key (INSERT ON CONFLICT), stored byte-identical replay, 409 in progress, 422 on reused key, concurrency test. My change/rejection: _fill in after review_
- C2. Asked: wallet port and mock operator, RFC 7807 on insufficient funds. Claude: WalletPort idempotent on transaction ref, in-memory operator (not our DB, on purpose), rollback-before-debit tombstone, 402 problem stored against the key, no round row. My change/rejection: _fill in after review_
- C3. Asked: seeded engine, same seed same outcome. Claude: SplitMix64 pinned to its reference output so replays never depend on the JDK, paytable in paytable.yml, bet must be a multiple of the 10 paylines, seed and outcome stored on the round. My change/rejection: _fill in after review_
- C4. Asked: state machine rejecting illegal transitions. Claude: transition table on the enum, compare-and-set UPDATE so a stale writer loses, round_transitions audit table, DB CHECK on state. My change/rejection: _fill in after review_
- C5. Asked: rollback on engine failure, credit retry then reconciliation, never credit twice. Claude: retries reuse the round's wallet reference, outcome stored before the credit, unknown-result debit cancelled (FAILED), DEBITED + flag when retries run out, reconciliation job and admin endpoint, fault injection incl. 'applied but response lost'. My change/rejection: _fill in after review_
- C6. Asked: paginated history and replay. Claude: newest-first with id tie-break for stable pages, max page size 100, replay re-runs the engine from the stored seed and refuses (409) if the paytable version changed. My change/rejection: _fill in after review_
- C7. Asked: daily loss and session time limits with reason codes. Claude: check and STARTED insert in one transaction under a per-player row lock (parallel bets cannot slip under the limit), UTC day, unsettled bets count as lost, session ends after 30 min idle, 403 problem with reasonCode. My change/rejection: _fill in after review_
