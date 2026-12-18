CREATE TABLE catalog_category (
    name TEXT PRIMARY KEY NOT NULL CHECK (length(name) BETWEEN 1 AND 60),
    normalized_name TEXT NOT NULL UNIQUE
);
INSERT OR IGNORE INTO catalog_category (name, normalized_name)
SELECT trim(category), lower(trim(category)) FROM product WHERE length(trim(category)) BETWEEN 1 AND 60;
