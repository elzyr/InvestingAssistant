CREATE INDEX IF NOT EXISTS idx_instrument_symbol_lower_trgm
    ON instrument USING gin (LOWER(symbol) gin_trgm_ops);

CREATE INDEX IF NOT EXISTS idx_instrument_name_lower_trgm
    ON instrument USING gin (LOWER(name) gin_trgm_ops);

CREATE INDEX IF NOT EXISTS idx_expense_tx_user_phrase
    ON expense_transaction(user_id, phrase_key)
    WHERE phrase_key IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_expense_tx_user_date_created
    ON expense_transaction(user_id, tx_date DESC, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_expense_rule_user_updated
    ON expense_merchant_rule(user_id, updated_at DESC);
