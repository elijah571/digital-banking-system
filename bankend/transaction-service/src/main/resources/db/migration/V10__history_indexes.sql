-- V10: the history of an account shows what it sent and what it received. Both searches use an index.
CREATE INDEX ix_transactions_sender ON transactions (sender_account_number, created_at);
CREATE INDEX ix_transactions_receiver ON transactions (receiver_account_number, created_at);
