-- A raised (looser) limit waits here for the cooling period before it is applied.
CREATE TABLE pending_limit_changes (
    player_id     VARCHAR(64) NOT NULL,
    limit_type    VARCHAR(32) NOT NULL,   -- DAILY_LOSS, SESSION_TIME
    new_value     BIGINT      NOT NULL,
    requested_at  TIMESTAMPTZ NOT NULL,
    effective_at  TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (player_id, limit_type)
);
