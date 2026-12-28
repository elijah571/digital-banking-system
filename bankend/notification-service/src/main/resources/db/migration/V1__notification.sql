-- V1: what the bell of the website and the app shows. One row for each person and event, so an event that Kafka sends twice is shown once.
CREATE TABLE notification (
  id         BIGINT       NOT NULL AUTO_INCREMENT,
  event_id   VARCHAR(80)  NOT NULL,
  user_id    VARCHAR(255) NOT NULL,
  kind       VARCHAR(20)  NOT NULL,
  title      VARCHAR(100) NOT NULL,
  message    VARCHAR(500) NOT NULL,
  created_at DATETIME(6)  NOT NULL,   -- UTC
  read_at    DATETIME(6)  NULL,       -- UTC
  PRIMARY KEY (id),
  UNIQUE KEY uk_notification_event_user (event_id, user_id),
  KEY idx_notification_user (user_id, id),
  KEY idx_notification_created (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
