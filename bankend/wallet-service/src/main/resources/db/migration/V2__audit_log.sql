-- V2: wallet_audit_log (wallet-plan 3.9). Expand only: a new table. Every PIN check writes one row in the same transaction as the
-- change it records. The table is append-only: UPDATE and DELETE are refused by the triggers below.
CREATE TABLE wallet_audit_log (
  id             BIGINT       NOT NULL AUTO_INCREMENT,
  occurred_at    DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  actor          VARCHAR(100) NULL,
  action         VARCHAR(100) NOT NULL,
  entity_type    VARCHAR(50)  NOT NULL,
  entity_id      VARCHAR(100) NOT NULL,
  correlation_id VARCHAR(100) NULL,
  details        JSON         NULL,
  PRIMARY KEY (id),
  KEY ix_audit_log_entity (entity_type, entity_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TRIGGER wallet_audit_log_no_update BEFORE UPDATE ON wallet_audit_log FOR EACH ROW
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'wallet_audit_log is append-only';

CREATE TRIGGER wallet_audit_log_no_delete BEFORE DELETE ON wallet_audit_log FOR EACH ROW
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'wallet_audit_log is append-only';
