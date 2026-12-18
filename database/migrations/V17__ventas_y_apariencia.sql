ALTER TABLE inventory_sale ADD COLUMN seller_id INTEGER;
DROP TRIGGER inventory_sale_no_update;
UPDATE inventory_sale SET seller_id = (
    SELECT id FROM sellers WHERE username = json_extract(inventory_sale.result_json, '$.performedBy') COLLATE BINARY
);
CREATE TRIGGER inventory_sale_no_update BEFORE UPDATE ON inventory_sale
BEGIN SELECT RAISE(ABORT, 'Las ventas completadas no se modifican'); END;
CREATE INDEX idx_sale_seller_day ON inventory_sale(seller_id, occurred_at, operation_id);

CREATE TABLE sale_void (
    sale_id TEXT PRIMARY KEY NOT NULL REFERENCES inventory_sale(operation_id),
    administrator_id INTEGER NOT NULL REFERENCES administrator(id),
    occurred_at INTEGER NOT NULL
);
CREATE TABLE appearance (
    id INTEGER PRIMARY KEY CHECK (id=1),
    logo TEXT, primary_color TEXT NOT NULL, sidebar_color TEXT NOT NULL
);
