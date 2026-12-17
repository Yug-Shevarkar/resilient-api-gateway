CREATE TABLE IF NOT EXISTS app_info (
                                        id SERIAL PRIMARY KEY,
                                        note VARCHAR(100) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT NOW()
    );

INSERT INTO app_info (note) VALUES ('Day 1 schema initialised');