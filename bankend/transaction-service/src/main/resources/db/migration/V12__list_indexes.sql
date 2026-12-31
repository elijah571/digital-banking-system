-- V12: the staff list sorted every transfer of the bank for each page. Now each way to sort and filter has an index.
CREATE INDEX ix_transactions_created ON transactions (created_at, id);
CREATE INDEX ix_transactions_status_created ON transactions (status, created_at, id);
CREATE INDEX ix_transactions_amount ON transactions (amount, created_at, id);
