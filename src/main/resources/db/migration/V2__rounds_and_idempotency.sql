CREATE TABLE rounds (
    id          UUID        PRIMARY KEY,
    player_id   VARCHAR(64) NOT NULL,
    game_id     VARCHAR(64) NOT NULL,
    bet_minor   BIGINT      NOT NULL CHECK (bet_minor > 0),
    win_minor   BIGINT,
    state       VARCHAR(16) NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL,
    updated_at  TIMESTAMPTZ NOT NULL
);
CREATE INDEX rounds_player_created_idx ON rounds (player_id, created_at DESC);

CREATE TABLE idempotency_keys (
    player_id     VARCHAR(64)  NOT NULL,
    idem_key      VARCHAR(128) NOT NULL,
    request_hash  VARCHAR(64)  NOT NULL,
    round_id      UUID         NOT NULL,
    status        VARCHAR(16)  NOT NULL,   -- IN_PROGRESS, COMPLETED
    http_status   INT,
    content_type  VARCHAR(64),
    response_body TEXT,
    created_at    TIMESTAMPTZ  NOT NULL,
    PRIMARY KEY (player_id, idem_key)
);
