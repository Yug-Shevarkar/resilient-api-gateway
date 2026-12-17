ALTER TABLE clients
    ADD COLUMN upstream_path_prefix VARCHAR(100),
    ADD COLUMN cache_ttl_seconds INTEGER NOT NULL DEFAULT 0;

ALTER TABLE clients
    ADD CONSTRAINT clients_cache_ttl_check CHECK (cache_ttl_seconds BETWEEN 0 AND 3600);

CREATE TABLE client_header_rules (
                                     id BIGSERIAL PRIMARY KEY,
                                     client_id BIGINT NOT NULL REFERENCES clients (id) ON DELETE CASCADE,
                                     direction VARCHAR(10) NOT NULL CHECK (direction IN ('REQUEST', 'RESPONSE')),
                                     action VARCHAR(10) NOT NULL CHECK (action IN ('SET', 'REMOVE')),
    header_name VARCHAR(100) NOT NULL,
    header_value VARCHAR(500),
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    CONSTRAINT header_rules_value_check CHECK (action = 'REMOVE' OR header_value IS NOT NULL)
);

CREATE INDEX idx_header_rules_client_id ON client_header_rules (client_id);