-- The page that a notice opens, such as support/12.
ALTER TABLE notification ADD COLUMN link VARCHAR(100) NULL;

-- A question or a report of a customer, and the talk about it with the staff.
CREATE TABLE support_ticket (
  id            BIGINT       NOT NULL AUTO_INCREMENT,
  user_id       VARCHAR(255) NOT NULL,
  user_name     VARCHAR(200) NOT NULL,
  user_email    VARCHAR(255) NOT NULL,
  category      VARCHAR(30)  NOT NULL,
  subject       VARCHAR(120) NOT NULL,
  status        VARCHAR(20)  NOT NULL,           -- WAITING (for the staff), ANSWERED, CLOSED
  assigned_to   VARCHAR(255) NULL,
  assigned_name VARCHAR(200) NULL,
  seen_message  BIGINT       NOT NULL DEFAULT 0, -- the last message that the customer saw
  created_at    DATETIME(6)  NOT NULL,           -- UTC, like all times here
  updated_at    DATETIME(6)  NOT NULL,
  closed_at     DATETIME(6)  NULL,
  PRIMARY KEY (id),
  KEY idx_support_ticket_user (user_id, updated_at),
  KEY idx_support_ticket_status (status, updated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE support_message (
  id          BIGINT        NOT NULL AUTO_INCREMENT,
  ticket_id   BIGINT        NOT NULL,
  author      VARCHAR(10)   NOT NULL,            -- CUSTOMER, STAFF or SYSTEM
  author_id   VARCHAR(255)  NULL,
  author_name VARCHAR(200)  NOT NULL,
  body        VARCHAR(4000) NOT NULL,
  created_at  DATETIME(6)   NOT NULL,
  PRIMARY KEY (id),
  KEY idx_support_message_ticket (ticket_id, id),
  KEY idx_support_message_author (author_id, created_at),
  CONSTRAINT fk_support_message_ticket FOREIGN KEY (ticket_id) REFERENCES support_ticket (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
