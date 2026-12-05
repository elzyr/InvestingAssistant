CREATE TABLE IF NOT EXISTS invite_codes (
    id UUID PRIMARY KEY,
    code VARCHAR(128) NOT NULL UNIQUE,
    created_at TIMESTAMP(6) NOT NULL DEFAULT NOW(),
    used_at TIMESTAMP(6),
    used_by_user_id UUID REFERENCES users(id) ON DELETE SET NULL
);
