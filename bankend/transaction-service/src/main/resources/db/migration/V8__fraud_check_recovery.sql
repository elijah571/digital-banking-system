-- V8: recovery of a held transfer whose fraud result never came. Expand only.
-- fraud_check_retries counts how often the check was asked for again. fraud_check_retry_at is the earliest moment of the next step.
ALTER TABLE transactions
  ADD COLUMN fraud_check_retries INT         NOT NULL DEFAULT 0,
  ADD COLUMN fraud_check_retry_at DATETIME(6) NULL;
CREATE INDEX ix_transaction_outbox_aggregate ON transaction_outbox (aggregate_id, topic);
