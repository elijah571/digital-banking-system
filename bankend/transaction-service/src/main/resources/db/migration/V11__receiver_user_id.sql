-- V11: who receives a transfer, so that person can be told too. Empty for older transfers.
ALTER TABLE transactions ADD COLUMN receiver_user_id VARCHAR(255) NULL;
