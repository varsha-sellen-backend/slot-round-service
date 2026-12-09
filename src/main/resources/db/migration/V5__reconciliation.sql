ALTER TABLE rounds ADD COLUMN needs_reconciliation BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE rounds ADD COLUMN reconciliation_reason VARCHAR(32);
CREATE INDEX rounds_needs_reconciliation_idx ON rounds (id) WHERE needs_reconciliation;
