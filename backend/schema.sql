-- Disaster Mesh Network -- backend schema
--
-- Safe to run repeatedly: every statement is IF NOT EXISTS, so a teammate who
-- already has meshdb (or meshdb_test) can re-apply it without losing rows.
--
-- JSON (camelCase)  ->  SQL (snake_case)
--   originDeviceId  ->  origin_device_id
--   everything else keeps its name
--
-- Timestamps are BIGINT Unix epoch MILLISECONDS (System.currentTimeMillis()).

CREATE TABLE IF NOT EXISTS messages (
    id TEXT PRIMARY KEY,
    type TEXT NOT NULL,
    urgency INTEGER NOT NULL,
    description TEXT,
    latitude DOUBLE PRECISION,
    longitude DOUBLE PRECISION,
    timestamp BIGINT NOT NULL,
    origin_device_id TEXT,
    status TEXT NOT NULL
);

-- Dashboard filters: ?urgency=4 is "urgency >= 4", ordered newest first inside
-- each urgency band.
CREATE INDEX IF NOT EXISTS idx_messages_urgency
    ON messages (urgency DESC);

CREATE INDEX IF NOT EXISTS idx_messages_status
    ON messages (status);

-- Supports ORDER BY urgency DESC, timestamp DESC, id ASC without a sort.
CREATE INDEX IF NOT EXISTS idx_messages_timestamp
    ON messages (timestamp DESC);

-- Defensive CHECK constraints. The API validates every field before writing, so
-- these never fire in normal operation; they are here so a manual psql INSERT
-- (or a future code path) cannot store a value the contract forbids.
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'messages_type_check'
    ) THEN
        ALTER TABLE messages
            ADD CONSTRAINT messages_type_check CHECK (type IN ('NEED', 'RESOURCE'));
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'messages_status_check'
    ) THEN
        ALTER TABLE messages
            ADD CONSTRAINT messages_status_check CHECK (status IN ('OPEN', 'RESOLVED'));
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'messages_urgency_check'
    ) THEN
        ALTER TABLE messages
            ADD CONSTRAINT messages_urgency_check CHECK (urgency BETWEEN 1 AND 5);
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'messages_timestamp_check'
    ) THEN
        ALTER TABLE messages
            ADD CONSTRAINT messages_timestamp_check CHECK (timestamp >= 0);
    END IF;
END
$$;
