-- Drops the removed expense analyzer feature (created in V3, altered in V4/V5)
DROP TABLE IF EXISTS expense_transaction CASCADE;
DROP TABLE IF EXISTS expense_statement CASCADE;
DROP TABLE IF EXISTS expense_merchant_rule CASCADE;
