-- V20: chargebacks and refunds of card deposits.
-- The customer may have spent the money already. Then the bank has paid, and the customer owes it. That debt is an asset of the bank.
INSERT INTO ledger_account (code, owner_type, owner_ref, type, currency)
VALUES ('CARD_DEBT:NGN', 'SYSTEM', NULL, 'ASSET', 'NGN');

CREATE TABLE card_reversal (
  id             BIGINT        NOT NULL AUTO_INCREMENT,
  reference      VARCHAR(60)   NOT NULL,                    -- Stripe's id of the dispute or refund
  deposit_id     VARCHAR(36)   NOT NULL,
  account_number VARCHAR(20)   NOT NULL,
  amount         DECIMAL(19,2) NOT NULL,
  owed           DECIMAL(19,2) NOT NULL DEFAULT 0,          -- what the account could not pay yet
  state          VARCHAR(20)   NOT NULL,
  created_at     DATETIME(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at     DATETIME(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  UNIQUE KEY uk_card_reversal_reference (reference),
  KEY ix_card_reversal_owed (owed),
  CONSTRAINT ck_card_reversal_state CHECK (state IN ('TAKEN', 'GIVEN_BACK')),
  CONSTRAINT ck_card_reversal_owed CHECK (amount > 0 AND owed >= 0 AND owed <= amount)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
