ALTER TABLE users
    ADD COLUMN IF NOT EXISTS friend_code VARCHAR(16),
    ADD COLUMN IF NOT EXISTS leaderboard_portfolio_id UUID REFERENCES portfolio(id) ON DELETE SET NULL;

DO $$
DECLARE
    alphabet CONSTANT TEXT := '23456789ABCDEFGHJKLMNPQRSTUVWXYZ';
    u RECORD;
    candidate TEXT;
    i INT;
BEGIN
    FOR u IN SELECT id FROM users WHERE friend_code IS NULL LOOP
        LOOP
            candidate := '';
            FOR i IN 1..8 LOOP
                candidate := candidate || substr(alphabet, 1 + floor(random() * 30)::int, 1);
            END LOOP;
            EXIT WHEN NOT EXISTS (SELECT 1 FROM users WHERE friend_code = candidate);
        END LOOP;
        UPDATE users SET friend_code = candidate WHERE id = u.id;
    END LOOP;
END $$;

ALTER TABLE users ALTER COLUMN friend_code SET NOT NULL;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'uq_users_friend_code'
    ) THEN
        ALTER TABLE users ADD CONSTRAINT uq_users_friend_code UNIQUE (friend_code);
    END IF;
END $$;

CREATE TABLE IF NOT EXISTS friendships (
    id UUID PRIMARY KEY,
    requester_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    addressee_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    status VARCHAR(16) NOT NULL CHECK (status IN ('PENDING', 'ACCEPTED')),
    created_at TIMESTAMP(6) NOT NULL,
    updated_at TIMESTAMP(6) NOT NULL,
    CHECK (requester_id <> addressee_id)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_friendships_pair
    ON friendships (LEAST(requester_id, addressee_id), GREATEST(requester_id, addressee_id));
CREATE INDEX IF NOT EXISTS idx_friendships_requester ON friendships(requester_id, status);
CREATE INDEX IF NOT EXISTS idx_friendships_addressee ON friendships(addressee_id, status);

CREATE TABLE IF NOT EXISTS leaderboard_snapshot (
    portfolio_id UUID NOT NULL REFERENCES portfolio(id) ON DELETE CASCADE,
    target_currency VARCHAR(10) NOT NULL,
    timeframe VARCHAR(16) NOT NULL,
    snapshot_date DATE NOT NULL,
    twr_pct NUMERIC(12, 2),
    portfolio_start_date DATE,
    partial_period BOOLEAN NOT NULL DEFAULT FALSE,
    status VARCHAR(16) NOT NULL CHECK (status IN ('RANKED', 'EMPTY', 'DEGRADED')),
    computed_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (portfolio_id, target_currency, timeframe)
);
