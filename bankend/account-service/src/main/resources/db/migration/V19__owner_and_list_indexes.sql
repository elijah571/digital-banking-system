-- V19: rules and indexes that were missing.
-- "My accounts" looked through every account of the bank, because owner_id had no index.
CREATE INDEX ix_accounts_owner ON accounts (owner_id, created_at);
-- The staff list, newest first.
CREATE INDEX ix_accounts_created ON accounts (created_at, id);
-- One person, one account. The code checks this first, but two requests at the same moment both passed that check.
ALTER TABLE accounts ADD UNIQUE KEY uk_accounts_email (email);
-- The last line of defence: whatever the code does, the database refuses a customer balance below zero.
ALTER TABLE ledger_account ADD CONSTRAINT ck_ledger_account_user_balance CHECK (owner_type = 'SYSTEM' OR balance >= 0);
