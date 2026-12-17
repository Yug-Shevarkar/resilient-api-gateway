CREATE TABLE clients (
                         id BIGSERIAL PRIMARY KEY,
                         name VARCHAR(100) NOT NULL UNIQUE,
                         path_prefix VARCHAR(100) NOT NULL UNIQUE,
                         base_url VARCHAR(500) NOT NULL,
                         timeout_ms INTEGER NOT NULL DEFAULT 5000,
                         enabled BOOLEAN NOT NULL DEFAULT TRUE,
                         created_at TIMESTAMP NOT NULL DEFAULT NOW(),
                         updated_at TIMESTAMP NOT NULL DEFAULT NOW()
);

INSERT INTO clients (name, path_prefix, base_url, timeout_ms) VALUES
                                                                  ('service-a', '/a', 'http://localhost:8081', 5000),
                                                                  ('service-b', '/b', 'http://localhost:8082', 5000);