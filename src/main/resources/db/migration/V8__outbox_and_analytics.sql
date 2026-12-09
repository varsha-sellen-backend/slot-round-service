CREATE TABLE outbox_events (
    id            UUID        PRIMARY KEY,
    aggregate_id  UUID        NOT NULL,
    event_type    VARCHAR(64) NOT NULL,
    payload       JSONB       NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL,
    published_at  TIMESTAMPTZ,
    attempts      INT         NOT NULL DEFAULT 0,
    last_error    TEXT
);
CREATE INDEX outbox_unpublished_idx ON outbox_events (created_at) WHERE published_at IS NULL;

-- Read model built by the round.settled consumer.
CREATE TABLE game_hourly_stats (
    game_id          VARCHAR(64) NOT NULL,
    hour_start       TIMESTAMPTZ NOT NULL,
    rounds           BIGINT      NOT NULL,
    total_bet_minor  BIGINT      NOT NULL,
    total_win_minor  BIGINT      NOT NULL,
    PRIMARY KEY (game_id, hour_start)
);

-- Kafka delivers at least once; the consumer records each event id so a redelivery is not counted twice.
CREATE TABLE processed_events (
    event_id      UUID        PRIMARY KEY,
    processed_at  TIMESTAMPTZ NOT NULL
);
