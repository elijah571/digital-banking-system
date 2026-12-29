-- The people a customer pays often. It has no money in it, and the name is what the customer typed: before each transfer the name of the
-- account is still checked with the bank.
CREATE TABLE beneficiary (
  id             BIGINT        NOT NULL AUTO_INCREMENT,
  user_id        VARCHAR(100)  NOT NULL,
  name           VARCHAR(120)  NOT NULL,
  bank_code      VARCHAR(20)   NOT NULL,
  bank_name      VARCHAR(200)  NOT NULL,
  account_number VARCHAR(20)   NOT NULL,
  created_at     DATETIME(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  UNIQUE KEY uk_beneficiary_account (user_id, bank_code, account_number)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
