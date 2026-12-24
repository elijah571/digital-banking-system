-- V9: what staff decided about a transfer that the security check stopped (status FLAGGED). The money already went back to the sender,
-- so a review moves no money. One review per transfer, and it is final.
CREATE TABLE transaction_risk_review (
  transaction_id VARCHAR(255) NOT NULL,
  outcome        ENUM('FRAUD','SAFE') NOT NULL,
  note           VARCHAR(200) NOT NULL,
  reviewed_by    VARCHAR(100) NOT NULL,
  reviewed_at    DATETIME(6)  NOT NULL,                  -- UTC
  PRIMARY KEY (transaction_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TRIGGER transaction_risk_review_no_update BEFORE UPDATE ON transaction_risk_review FOR EACH ROW
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a risk review is final';
CREATE TRIGGER transaction_risk_review_no_delete BEFORE DELETE ON transaction_risk_review FOR EACH ROW
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a risk review is final';
