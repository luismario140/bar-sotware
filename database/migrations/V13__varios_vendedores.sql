CREATE TABLE sellers (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    username TEXT NOT NULL COLLATE NOCASE UNIQUE,
    pin_hash TEXT NOT NULL,
    credential_version INTEGER NOT NULL DEFAULT 1,
    failed_attempts INTEGER NOT NULL DEFAULT 0,
    locked_until INTEGER NOT NULL DEFAULT 0
);
INSERT INTO sellers (id, username, pin_hash, credential_version, failed_attempts, locked_until)
SELECT id, username, pin_hash, credential_version, failed_attempts, locked_until FROM seller_access;
DROP TABLE seller_access;
