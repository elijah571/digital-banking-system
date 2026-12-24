-- V17: a blocked account is opened again only when a second member of staff agrees.
-- The database checks the most important rules too, so a mistake in the code cannot skip them.
CREATE TABLE account_unblock_request (
  id              BIGINT       NOT NULL AUTO_INCREMENT,
  account_number  VARCHAR(50)  NOT NULL,
  reason          VARCHAR(200) NOT NULL,
  requested_by    VARCHAR(100) NOT NULL,
  requested_by_email VARCHAR(255) NULL,                   -- for the second person, who may not see the staff list
  created_at      DATETIME(6)  NOT NULL,                  -- the times are UTC
  expires_at      DATETIME(6)  NOT NULL,
  status          ENUM('PENDING','APPROVED','REJECTED','EXPIRED') NOT NULL DEFAULT 'PENDING',
  decided_by      VARCHAR(100) NULL,
  decided_by_email VARCHAR(255) NULL,
  decided_at      DATETIME(6)  NULL,
  decision_reason VARCHAR(200) NULL,
  -- Only one request may wait for each account.
  waiting_account VARCHAR(50)  GENERATED ALWAYS AS (IF(status = 'PENDING', account_number, NULL)) STORED,
  PRIMARY KEY (id),
  UNIQUE KEY uk_unblock_waiting (waiting_account),
  KEY ix_unblock_status (status, id),
  CONSTRAINT ck_unblock_two_people CHECK (status <> 'APPROVED' OR (decided_by IS NOT NULL AND decided_by <> requested_by))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- What the second person approves is what the first person asked for, and a decision is final.
CREATE TRIGGER account_unblock_request_guard BEFORE UPDATE ON account_unblock_request FOR EACH ROW
BEGIN
  IF OLD.status <> 'PENDING' OR NEW.account_number <> OLD.account_number OR NEW.reason <> OLD.reason
     OR NEW.requested_by <> OLD.requested_by OR NOT (NEW.requested_by_email <=> OLD.requested_by_email)
     OR NEW.created_at <> OLD.created_at OR NEW.expires_at <> OLD.expires_at THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'an unblock request cannot be changed, only decided once';
  END IF;
END;
CREATE TRIGGER account_unblock_request_no_delete BEFORE DELETE ON account_unblock_request FOR EACH ROW
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'account_unblock_request rows are never deleted';
