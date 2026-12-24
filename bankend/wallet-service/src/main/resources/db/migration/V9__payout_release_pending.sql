ALTER TABLE outbound_payout
  ADD COLUMN release_pending BOOLEAN NOT NULL DEFAULT FALSE AFTER failure_reason;
