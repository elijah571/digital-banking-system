-- V6: a new customer confirms the email with a code of 6 digits, and not with a link. One row for each person: a new code replaces the
-- old one. A short code can be guessed, so the row counts the tries, and how many codes the person got in the last hour.
CREATE TABLE email_code (
  user_id        VARCHAR(255) NOT NULL,
  code_hash      VARCHAR(100) NOT NULL,
  expires_at     DATETIME(6)  NOT NULL,
  tries_left     INT          NOT NULL,
  sent_at        DATETIME(6)  NOT NULL,
  hour_started_at DATETIME(6) NOT NULL,
  sent_this_hour INT          NOT NULL,
  PRIMARY KEY (user_id),
  CONSTRAINT fk_email_code_user FOREIGN KEY (user_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
