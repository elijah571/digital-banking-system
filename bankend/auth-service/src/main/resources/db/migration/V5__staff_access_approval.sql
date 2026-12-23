-- V5: giving or changing staff access is first a request, and a second super admin approves it (ROLE-1).
-- The database checks the most important rules too, so a mistake in the code cannot skip them. The times are UTC.
CREATE TABLE staff_access_request (
  id                BIGINT       NOT NULL AUTO_INCREMENT,
  user_id           VARCHAR(255) NOT NULL,
  previous_role     VARCHAR(40)  NOT NULL,
  previous_enabled  BIT(1)       NOT NULL,
  requested_role    VARCHAR(40)  NOT NULL,
  requested_enabled BIT(1)       NOT NULL,
  requested_by      VARCHAR(255) NOT NULL,
  created_at        DATETIME(6)  NOT NULL,
  expires_at        DATETIME(6)  NOT NULL,
  status            ENUM('PENDING','APPROVED','REJECTED') NOT NULL DEFAULT 'PENDING',
  decided_by        VARCHAR(255) NULL,
  decided_at        DATETIME(6)  NULL,
  PRIMARY KEY (id),
  KEY ix_staff_access_request_status (status, id),
  KEY ix_staff_access_request_user (user_id, status),
  CONSTRAINT fk_staff_access_request_user FOREIGN KEY (user_id) REFERENCES users (id),
  CONSTRAINT ck_staff_access_two_admins CHECK (status <> 'APPROVED'
    OR (decided_by IS NOT NULL AND decided_by <> requested_by AND decided_by <> user_id))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- What the second admin approves is what the first admin asked for, and a decision is final.
CREATE TRIGGER staff_access_request_guard BEFORE UPDATE ON staff_access_request FOR EACH ROW
BEGIN
  IF OLD.status <> 'PENDING' OR NEW.user_id <> OLD.user_id OR NEW.previous_role <> OLD.previous_role
     OR NEW.previous_enabled <> OLD.previous_enabled OR NEW.requested_role <> OLD.requested_role
     OR NEW.requested_enabled <> OLD.requested_enabled OR NEW.requested_by <> OLD.requested_by
     OR NEW.created_at <> OLD.created_at OR NEW.expires_at <> OLD.expires_at THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'an access request cannot be changed, only decided once';
  END IF;
END;
CREATE TRIGGER staff_access_request_no_delete BEFORE DELETE ON staff_access_request FOR EACH ROW
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'staff_access_request rows are never deleted';
