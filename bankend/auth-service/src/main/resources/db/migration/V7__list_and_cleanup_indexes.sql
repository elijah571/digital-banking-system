-- V7: the staff list of users, newest first, and the cleanup of old tokens.
CREATE INDEX ix_users_created ON users (created_at, id);
CREATE INDEX ix_auth_tokens_expires ON auth_tokens (expires_at);
