CREATE TABLE player_limits (
    player_id                   VARCHAR(64) PRIMARY KEY,
    daily_loss_limit_minor      BIGINT CHECK (daily_loss_limit_minor >= 0),
    session_time_limit_seconds  INT    CHECK (session_time_limit_seconds > 0),
    self_excluded_until         TIMESTAMPTZ,
    updated_at                  TIMESTAMPTZ NOT NULL
);

CREATE TABLE player_sessions (
    player_id         VARCHAR(64) PRIMARY KEY,
    started_at        TIMESTAMPTZ NOT NULL,
    last_activity_at  TIMESTAMPTZ NOT NULL
);
