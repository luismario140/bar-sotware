-- Conservar las categorías y productos existentes al actualizar.
INSERT OR IGNORE INTO catalog_category (name, normalized_name) VALUES
    ('Micheladas', 'micheladas'),
    ('Cervezas', 'cervezas'),
    ('Bebidas sin alcohol - energizantes', 'bebidas sin alcohol - energizantes');
