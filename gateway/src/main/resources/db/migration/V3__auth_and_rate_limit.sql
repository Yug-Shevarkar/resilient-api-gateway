ALTER TABLE clients
    ADD COLUMN auth_type VARCHAR(20) NOT NULL DEFAULT 'NONE',
    ADD COLUMN rate_limit_capacity INTEGER NOT NULL DEFAULT 20,
    ADD COLUMN rate_limit_refill_per_sec INTEGER NOT NULL DEFAULT 10;

ALTER TABLE clients
    ADD CONSTRAINT clients_auth_type_check CHECK (auth_type IN ('NONE', 'API_KEY', 'JWT'));

CREATE TABLE api_keys (
                          id BIGSERIAL PRIMARY KEY,
                          client_id BIGINT NOT NULL REFERENCES clients (id) ON DELETE CASCADE,
                          label VARCHAR(100) NOT NULL,
                          key_prefix VARCHAR(12) NOT NULL,
                          key_hash VARCHAR(64) NOT NULL UNIQUE,
                          enabled BOOLEAN NOT NULL DEFAULT TRUE,
                          created_at TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_api_keys_client_id ON api_keys (client_id);