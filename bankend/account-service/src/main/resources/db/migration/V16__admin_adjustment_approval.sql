-- V16: an admin credit or deduct is first a request, and a second admin approves it (ADM-1).
-- The database checks the most important rules too, so a mistake in the code cannot skip them.
CREATE TABLE admin_adjustment_request (
  id              BIGINT         NOT NULL AUTO_INCREMENT,
  direction       ENUM('CREDIT','DEDUCT') NOT NULL,
  account_number  VARCHAR(50)    CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
  amount          DECIMAL(19, 4) NOT NULL,
  currency        CHAR(3)        NOT NULL,
  reason          VARCHAR(200)   CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
  idempotency_key VARCHAR(100)   CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
  requested_by    VARCHAR(100)   NOT NULL,
  created_at      DATETIME(6)    NOT NULL,                  -- the times are UTC
  expires_at      DATETIME(6)    NOT NULL,
  status          ENUM('PENDING','APPROVED','REJECTED') NOT NULL DEFAULT 'PENDING',
  decided_by      VARCHAR(100)   NULL,
  decided_at      DATETIME(6)    NULL,
  decision_reason VARCHAR(200)   NULL,
  entry_id        BIGINT         NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_adjustment_request_key (requested_by, idempotency_key),
  KEY ix_adjustment_request_status (status, id),
  CONSTRAINT ck_adjustment_amount CHECK (amount > 0),
  CONSTRAINT ck_adjustment_two_admins CHECK (status <> 'APPROVED' OR (decided_by IS NOT NULL AND decided_by <> requested_by AND entry_id IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- What the second admin approves is what the first admin asked for, and a decision is final.
CREATE TRIGGER admin_adjustment_request_guard BEFORE UPDATE ON admin_adjustment_request FOR EACH ROW
BEGIN
  IF OLD.status <> 'PENDING' OR NEW.direction <> OLD.direction OR NEW.account_number <> OLD.account_number
     OR NEW.amount <> OLD.amount OR NEW.currency <> OLD.currency OR NEW.reason <> OLD.reason
     OR NEW.requested_by <> OLD.requested_by OR NEW.idempotency_key <> OLD.idempotency_key
     OR NEW.created_at <> OLD.created_at OR NEW.expires_at <> OLD.expires_at THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'an adjustment request cannot be changed, only decided once';
  END IF;
END;
CREATE TRIGGER admin_adjustment_request_no_delete BEFORE DELETE ON admin_adjustment_request FOR EACH ROW
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'admin_adjustment_request rows are never deleted';
