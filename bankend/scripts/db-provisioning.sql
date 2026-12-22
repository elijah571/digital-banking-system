-- Least-privilege MySQL provisioning for production (audit finding #7).
-- OBSOLETE for the current shared-schema production configuration. Do not run
-- this script for the current deployment: it provisions separate databases and
-- users. Provision MYSQL_DATABASE and a migration-capable MYSQL_USER in the
-- managed database provider instead. This remains as a reference for older installs.
--
-- In dev/Compose the services connect as root and auto-create their schema
-- (createDatabaseIfNotExist=true). In PRODUCTION that is inappropriate: each
-- service should own only its own schema and hold only DML + the DDL that
-- Flyway needs for migrations — never CREATE DATABASE or access to a sibling
-- service's schema.
--
-- How to use (run once as an admin user against the production MySQL):
--   mysql -h <host> -u <admin> -p < db-provisioning.sql
-- then set, per service, MYSQL_USER / MYSQL_PASSWORD to the matching
-- credentials below and MYSQL_CREATE_DB=false, MYSQL_SSL_MODE=VERIFY_IDENTITY.
--
-- Replace every 'CHANGE_ME_*' password before running. Do NOT commit real
-- passwords; inject them from your secret store.

-- ----- schemas (pre-created so no service needs CREATE DATABASE) -----
CREATE DATABASE IF NOT EXISTS auth_db            CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS account_db         CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS wallet_db          CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS transaction_db     CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS payment_db         CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS notification_db     CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS fraud_detection_db CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

-- ----- per-service users, each scoped to ONE schema -----
-- The grant set covers runtime DML plus the DDL Flyway applies during startup
-- migrations (CREATE/ALTER/DROP/INDEX/REFERENCES). It does NOT include
-- CREATE USER, GRANT, FILE, SUPER, PROCESS, or access to other schemas.
-- '%' host assumes the app connects over the network; tighten to a subnet if possible.

CREATE USER IF NOT EXISTS 'auth_svc'@'%'         IDENTIFIED BY 'CHANGE_ME_auth';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, DROP, INDEX, REFERENCES ON auth_db.*            TO 'auth_svc'@'%';

CREATE USER IF NOT EXISTS 'account_svc'@'%'      IDENTIFIED BY 'CHANGE_ME_account';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, DROP, INDEX, REFERENCES ON account_db.*         TO 'account_svc'@'%';

CREATE USER IF NOT EXISTS 'wallet_svc'@'%'       IDENTIFIED BY 'CHANGE_ME_wallet';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, DROP, INDEX, REFERENCES ON wallet_db.*          TO 'wallet_svc'@'%';

CREATE USER IF NOT EXISTS 'transaction_svc'@'%'  IDENTIFIED BY 'CHANGE_ME_transaction';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, DROP, INDEX, REFERENCES ON transaction_db.*     TO 'transaction_svc'@'%';

CREATE USER IF NOT EXISTS 'payment_svc'@'%'      IDENTIFIED BY 'CHANGE_ME_payment';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, DROP, INDEX, REFERENCES ON payment_db.*         TO 'payment_svc'@'%';

CREATE USER IF NOT EXISTS 'notification_svc'@'%' IDENTIFIED BY 'CHANGE_ME_notification';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, DROP, INDEX, REFERENCES ON notification_db.*    TO 'notification_svc'@'%';

CREATE USER IF NOT EXISTS 'fraud_svc'@'%'        IDENTIFIED BY 'CHANGE_ME_fraud';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, DROP, INDEX, REFERENCES ON fraud_detection_db.* TO 'fraud_svc'@'%';

FLUSH PRIVILEGES;
