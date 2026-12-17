ALTER TABLE clients
    ADD COLUMN circuit_breaker_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN retry_attempts INTEGER NOT NULL DEFAULT 2,
    ADD COLUMN fallback_message VARCHAR(500);

ALTER TABLE clients
    ADD CONSTRAINT clients_retry_attempts_check CHECK (retry_attempts BETWEEN 0 AND 5);