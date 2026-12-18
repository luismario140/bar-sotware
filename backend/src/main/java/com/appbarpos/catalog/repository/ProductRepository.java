package com.appbarpos.catalog.repository;

import com.appbarpos.catalog.domain.Product;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.annotation.DependsOn;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@DependsOn("flyway")
public class ProductRepository {
    private final JdbcTemplate jdbc;
    private static final String SELECT = "SELECT p.*, " +
            "(SELECT price_minor FROM sale_presentation WHERE product_id = p.id AND kind = 'UNIT' AND active = 1) unit_price, " +
            "(SELECT price_minor FROM sale_presentation WHERE product_id = p.id AND kind = 'SHOT' AND active = 1) shot_price FROM product p";

    public ProductRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public List<String> categories() {
        return jdbc.queryForList("SELECT name FROM catalog_category ORDER BY name COLLATE NOCASE", String.class);
    }
    public void addCategory(String name, String normalized) {
        jdbc.update("INSERT INTO catalog_category (name, normalized_name) VALUES (?, ?)", name, normalized);
    }
    public void deleteCategory(String name) { jdbc.update("DELETE FROM catalog_category WHERE name = ?", name); }
    public record InventoryMovement(String id, String kind, long quantity, long occurredAt, String product, String actor) { }
    public List<InventoryMovement> inventoryMovements() {
        return inventoryMovements(null, null, null);
    }
    public List<InventoryMovement> inventoryMovements(String kind, Long beforeTime, String beforeId) {
        String filter = kind == null ? "" : " WHERE m.kind = ?" + (beforeTime == null ? "" : " AND (m.occurred_at < ? OR (m.occurred_at = ? AND m.id < ?))");
        Object[] args = kind == null ? new Object[] {} : beforeTime == null ? new Object[] {kind} : new Object[] {kind, beforeTime, beforeTime, beforeId};
        var mapper = tools.jackson.databind.json.JsonMapper.builder().build();
        return jdbc.query("SELECT m.id, m.kind, m.quantity, m.occurred_at, m.result_json, m.performed_by, s.result_json AS sale_json FROM inventory_movement m LEFT JOIN inventory_sale s ON s.operation_id=m.sale_id" + filter + (kind == null ? " WHERE " : " AND ") + "NOT EXISTS (SELECT 1 FROM sale_void WHERE sale_id=m.sale_id)" + " ORDER BY m.occurred_at DESC, m.id DESC LIMIT " + (kind == null ? 200 : 500), (rs, row) -> {
            var product = mapper.readValue(rs.getString("result_json"), Product.class);
            var sale = rs.getString("sale_json");
            String actor = rs.getString("performed_by");
            if (actor == null && sale != null) actor = mapper.readValue(sale, com.appbarpos.catalog.domain.SaleReceipt.class).performedBy();
            return new InventoryMovement(rs.getString("id"), rs.getString("kind"), rs.getLong("quantity"), rs.getLong("occurred_at"), product.name(), actor);
        }, args);
    }

    private Product map(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new Product(rs.getString("id"), rs.getString("name"), rs.getString("category"), rs.getBoolean("active"),
                rs.getInt("version"), nullableLong(rs, "unit_price"),
                nullableLong(rs, "shot_price"), rs.getString("image_id"),
                rs.getLong("quantity_sold"), rs.getLong("quantity_remaining"), rs.getString("serving_kind") != null ? rs.getString("serving_kind") : rs.getString("package_kind"),
                rs.getObject("volume_ml") == null ? null : rs.getInt("volume_ml"));
    }

    private Long nullableLong(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static final String VISIBLE = " NOT EXISTS (SELECT 1 FROM product_deletion d WHERE d.product_id = p.id)";
    public List<Product> list() { return jdbc.query(SELECT + " WHERE" + VISIBLE + " ORDER BY p.name COLLATE NOCASE, p.id", this::map); }
    public Optional<Product> find(String id) { return jdbc.query(SELECT + " WHERE p.id = ? AND" + VISIBLE, this::map, id).stream().findFirst(); }

    public void delete(String operation, String product, long administrator, String hash, String result, long now) {
        jdbc.update("INSERT INTO product_deletion (operation_id, product_id, administrator_id, request_hash, result_json, occurred_at) VALUES (?, ?, ?, ?, ?, ?)",
                operation, product, administrator, hash, result, now);
    }

    public void save(Product product, boolean create, long now) {
        boolean serving = "VASO".equals(product.packageKind()) || "COPA".equals(product.packageKind());
        String packageKind = serving ? null : product.packageKind();
        String servingKind = serving ? product.packageKind() : null;
        if (create) {
            jdbc.update("INSERT INTO product (id, name, category, active, image_id, version, created_at, updated_at, quantity_sold, quantity_remaining, package_kind, volume_ml, serving_kind) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    product.id(), product.name(), product.category(), product.active(), product.imageId(), product.version(), now, now,
                    product.quantitySold(), product.quantityRemaining(), packageKind, product.volumeMl(), servingKind);
        } else {
            int changed = jdbc.update("UPDATE product SET name = ?, category = ?, active = ?, image_id = ?, version = ?, updated_at = ?, quantity_sold = ?, quantity_remaining = ?, package_kind = ?, volume_ml = ?, serving_kind = ? WHERE id = ? AND version = ?",
                    product.name(), product.category(), product.active(), product.imageId(), product.version(), now,
                    product.quantitySold(), product.quantityRemaining(), packageKind, product.volumeMl(), servingKind, product.id(), product.version() - 1);
            if (changed != 1) throw new com.appbarpos.catalog.application.CatalogException(org.springframework.http.HttpStatus.CONFLICT,
                    "VERSION_CONFLICT", "El producto cambió. Actualiza el catálogo antes de editarlo.");
        }
        presentation(product.id(), "UNIT", product.unitPriceMinor());
        presentation(product.id(), "SHOT", product.shotPriceMinor());
    }

    private void presentation(String productId, String kind, Long price) {
        if (price == null) {
            jdbc.update("UPDATE sale_presentation SET active = 0 WHERE product_id = ? AND kind = ?", productId, kind);
        } else {
            jdbc.update("INSERT INTO sale_presentation (id, product_id, kind, price_minor, currency, active) VALUES (?, ?, ?, ?, 'COP', 1) " +
                            "ON CONFLICT(product_id, kind) DO UPDATE SET price_minor = excluded.price_minor, active = 1",
                    UUID.randomUUID().toString(), productId, kind, price);
        }
    }

    public Optional<Operation> operation(String id) {
        return jdbc.query("SELECT request_hash, result_json FROM product_operation WHERE id = ? UNION ALL SELECT request_hash, result_json FROM product_deletion WHERE operation_id = ? " +
                        "UNION ALL SELECT request_hash, result_json FROM inventory_movement WHERE operation_id = ? AND kind = 'RESTOCK' " +
                        "UNION ALL SELECT request_hash, result_json FROM inventory_sale WHERE operation_id = ? " +
                        "UNION ALL SELECT request_hash, result_json FROM account_operation WHERE operation_id = ? " +
                        "UNION ALL SELECT request_hash, result_json FROM account_cancellation WHERE operation_id = ?",
                (rs, row) -> new Operation(rs.getString(1), rs.getString(2)), id, id, id, id, id, id).stream().findFirst();
    }

    public void sale(String operation, long administrator, String hash, long total, String result, long now, Long sellerId) {
        jdbc.update("INSERT INTO inventory_sale VALUES (?, ?, ?, ?, ?, ?, ?)", operation, administrator, hash, total, result, now, sellerId);
    }

    public List<String> sales(int page, Long sellerId, long start, long end) {
        String scope = sellerId == null ? "" : " AND seller_id=? AND occurred_at>=? AND occurred_at<?";
        Object[] args = sellerId == null ? new Object[]{page * 20} : new Object[]{sellerId, start, end, page * 20};
        return jdbc.queryForList("SELECT result_json FROM inventory_sale s WHERE NOT EXISTS " +
                "(SELECT 1 FROM sale_void WHERE sale_id=s.operation_id)" + scope +
                " ORDER BY occurred_at DESC, operation_id DESC LIMIT 21 OFFSET ?", String.class, args);
    }

    public boolean sellerSale(String id, long sellerId, long start, long end) {
        return jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM inventory_sale WHERE operation_id=? " +
                "AND seller_id=? AND occurred_at>=? AND occurred_at<?)", Boolean.class, id, sellerId, start, end);
    }

    public boolean voidSale(String id, long admin, long now, Long sellerId) {
        return jdbc.update("INSERT INTO sale_void (sale_id, administrator_id, occurred_at, seller_id) " +
                "SELECT operation_id, ?, ?, ? FROM inventory_sale WHERE operation_id=? " +
                "ON CONFLICT(sale_id) DO NOTHING", admin, now, sellerId, id) == 1;
    }

    public record SoldItem(String product, long quantity) {}
    public List<SoldItem> soldItems(String sale) {
        return jdbc.query("SELECT product_id, quantity FROM inventory_movement WHERE sale_id=? AND kind='SALE'",
                (rs, row) -> new SoldItem(rs.getString(1), rs.getLong(2)), sale);
    }

    public List<String> accounts() {
        return jdbc.query("SELECT result_json FROM customer_account WHERE status = 'OPEN' ORDER BY updated_at DESC, id", (rs, row) -> rs.getString(1));
    }

    public Optional<String> account(String id) {
        return jdbc.query("SELECT result_json FROM customer_account WHERE id = ? AND status = 'OPEN'", (rs, row) -> rs.getString(1), id).stream().findFirst();
    }

    public void account(com.appbarpos.catalog.domain.OpenAccount account, boolean create, String operation, long administrator, String hash, String result, long now) {
        if (create) jdbc.update("INSERT INTO customer_account VALUES (?, ?, 'OPEN', ?, ?, ?, NULL)", account.id(), account.version(), result, account.createdAt(), now);
        else {
            int changed = jdbc.update("UPDATE customer_account SET version = ?, result_json = ?, updated_at = ? WHERE id = ? AND version = ? AND status = 'OPEN'", account.version(), result, now, account.id(), account.version() - 1);
            if (changed != 1) throw com.appbarpos.catalog.application.CatalogException.invalid("La cuenta cambió. Vuelve a abrirla.");
        }
        jdbc.update("INSERT INTO account_operation VALUES (?, ?, ?, ?, ?, ?)", operation, account.id(), administrator, hash, result, now);
    }

    public void closeAccount(String id, int version, String sale, long now) {
        int changed = jdbc.update("UPDATE customer_account SET status = 'CLOSED', version = version + 1, updated_at = ?, closed_sale_id = ? WHERE id = ? AND version = ? AND status = 'OPEN'", now, sale, id, version);
        if (changed != 1) throw com.appbarpos.catalog.application.CatalogException.invalid("La cuenta cambió. Vuelve a abrirla.");
    }

    public List<String> cancellations() {
        return jdbc.query("SELECT result_json FROM account_cancellation ORDER BY occurred_at DESC, operation_id DESC LIMIT 20", (rs, row) -> rs.getString(1));
    }

    public void cancelAccount(String id, int version, String operation, long administrator, String hash, String result, long now) {
        closeAccount(id, version, null, now);
        jdbc.update("INSERT INTO account_cancellation VALUES (?, ?, ?, ?, ?, ?)", operation, id, administrator, hash, result, now);
    }

    public void movement(String operation, String product, String sale, long administrator, String kind, long quantity,
                         String hash, String before, String after, long now) {
        movement(operation, product, sale, administrator, kind, quantity, hash, before, after, now, null);
    }
    public void movement(String operation, String product, String sale, long administrator, String kind, long quantity,
                         String hash, String before, String after, long now, String actor) {
        jdbc.update("INSERT INTO inventory_movement (id, operation_id, product_id, sale_id, administrator_id, kind, quantity, request_hash, before_json, result_json, occurred_at, performed_by) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID().toString(), operation, product, sale, administrator, kind, quantity, hash, before, after, now, actor);
    }

    public boolean imageReferenced(String id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM product WHERE image_id = ?", Integer.class, id) > 0;
    }

    public void audit(String id, String productId, long admin, String action, String hash, String before, String after, long now) {
        jdbc.update("INSERT INTO product_operation VALUES (?, ?, ?, ?, ?, ?, ?, ?)", id, productId, admin, action, hash, before, after, now);
    }

    public record Operation(String hash, String result) { }
}
