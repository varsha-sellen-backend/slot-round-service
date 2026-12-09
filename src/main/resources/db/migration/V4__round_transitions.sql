CREATE TABLE round_transitions (
    id          BIGSERIAL   PRIMARY KEY,
    round_id    UUID        NOT NULL REFERENCES rounds (id) ON DELETE CASCADE,
    from_state  VARCHAR(16) NOT NULL,
    to_state    VARCHAR(16) NOT NULL,
    at          TIMESTAMPTZ NOT NULL
);
CREATE INDEX round_transitions_round_idx ON round_transitions (round_id);

-- Second line of defence: the database refuses states it does not know.
ALTER TABLE rounds ADD CONSTRAINT rounds_state_check
    CHECK (state IN ('STARTED', 'DEBITED', 'SETTLED', 'ROLLED_BACK', 'FAILED'));
