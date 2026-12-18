package com.appbarpos.catalog.application;

import com.appbarpos.catalog.api.ProductCommands;
import com.appbarpos.catalog.domain.Product;
import com.appbarpos.catalog.domain.CatalogCategories;
import com.appbarpos.catalog.domain.SaleReceipt;
import com.appbarpos.catalog.domain.SalesHistory;
import com.appbarpos.catalog.domain.OpenAccount;
import com.appbarpos.catalog.domain.AccountCancellation;
import com.appbarpos.catalog.infrastructure.ProductImages;
import com.appbarpos.catalog.repository.ProductRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.HexFormat;
import java.util.List;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@Service
public class ProductService {
    private final ProductRepository repository;
    private final ProductImages images;
    private final TransactionTemplate transaction;
    private final Clock clock;
    private final JsonMapper json = JsonMapper.builder().build();

    public ProductService(ProductRepository repository, ProductImages images, PlatformTransactionManager manager, Clock clock) {
        this.repository = repository; this.images = images; this.clock = clock;
        transaction = new TransactionTemplate(manager);
    }

    public List<Product> list() { return repository.list(); }
    public List<ProductRepository.InventoryMovement> inventoryMovements() { return repository.inventoryMovements(); }
    public List<ProductRepository.InventoryMovement> inventoryMovements(String kind, Long beforeTime, String beforeId) { return repository.inventoryMovements(kind, beforeTime, beforeId); }
    public List<String> categories() { return repository.categories(); }
    public synchronized String createCategory(String raw) {
        String name = text(raw, 60, false);
        String normalized = java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase(java.util.Locale.ROOT);
        if (repository.categories().stream().anyMatch(existing -> java.text.Normalizer.normalize(existing, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase(java.util.Locale.ROOT).equals(normalized))) {
            throw CatalogException.invalid("Ya existe una categoría con ese nombre.");
        }
        repository.addCategory(name, normalized);
        return name;
    }
    public synchronized List<String> deleteCategory(String raw) {
        String name = category(raw);
        if (CatalogCategories.isFixed(name)) {
            throw CatalogException.invalid("La categoría " + name + " es fija y no se puede eliminar.");
        }
        if (repository.list().stream().anyMatch(product -> product.category().equals(name))) {
            throw CatalogException.invalid("No se puede eliminar una categoría que tiene productos. Muévelos o elimínalos primero.");
        }
        repository.deleteCategory(name);
        return repository.categories();
    }
    private String category(String value) {
        String key = java.text.Normalizer.normalize(value == null ? "" : value.strip(), java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase(java.util.Locale.ROOT);
        return repository.categories().stream().filter(name -> java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase(java.util.Locale.ROOT).equals(key)).findFirst()
                .orElseThrow(() -> CatalogException.invalid("Selecciona una categoría existente."));
    }
    public List<OpenAccount> accounts() {
        return repository.accounts().stream().map(value -> json.readValue(value, OpenAccount.class)).toList();
    }

    public List<AccountCancellation> cancellations() {
        return repository.cancellations().stream().map(value -> json.readValue(value, AccountCancellation.class)).toList();
    }

    public synchronized AccountCancellation cancelAccount(ProductCommands.CancelAccount input, long administrator) {
        uuid(input.operationId()); uuid(input.accountId());
        String hash = hash(json.writeValueAsString(List.of("CANCEL_ACCOUNT", input, administrator)));
        return transaction.execute(status -> {
            AccountCancellation previousResult = replay(input.operationId(), hash, AccountCancellation.class);
            if (previousResult != null) return previousResult;
            var account = account(input.accountId(), input.expectedVersion());
            long now = clock.millis();
            var released = new ArrayList<Product>();
            for (var reservation : reservations(account).entrySet()) {
                Product before = find(reservation.getKey());
                Product after = withStock(before, before.quantitySold(), addQuantity(before.quantityRemaining(), reservation.getValue()));
                repository.save(after, false, now);
                released.add(after);
            }
            var result = new AccountCancellation(input.operationId(), account, administrator, now, List.copyOf(released));
            repository.cancelAccount(account.id(), account.version(), input.operationId(), administrator, hash, json.writeValueAsString(result), now);
            return result;
        });
    }

    private OpenAccount account(String id, Integer expectedVersion) {
        uuid(id);
        var account = repository.account(id).map(value -> json.readValue(value, OpenAccount.class))
                .orElseThrow(() -> CatalogException.invalid("La cuenta ya se cerró o no existe."));
        if (expectedVersion == null || account.version() != expectedVersion) {
            throw new CatalogException(HttpStatus.CONFLICT, "VERSION_CONFLICT", "La cuenta cambió. Vuelve a abrirla antes de guardar.");
        }
        return account;
    }

    private String payment(String value) {
        if (!"EFECTIVO".equals(value) && !"TRANSFERENCIA".equals(value)) throw CatalogException.invalid("Selecciona Efectivo o Transferencia.");
        return value;
    }

    private String accountName(String value) {
        String name = value == null ? "" : value.strip();
        if (name.length() > 80 || name.codePoints().anyMatch(Character::isISOControl)) throw CatalogException.invalid("El nombre de la cuenta admite hasta 80 caracteres y no admite saltos de línea.");
        return name.isEmpty() ? null : name;
    }

    private SaleReceipt.Line reserved(OpenAccount account, String product) {
        return account == null ? null : account.lines().stream().filter(line -> line.product().id().equals(product)).findFirst().orElse(null);
    }

    private boolean isMichelada(Product product) {
        return java.text.Normalizer.normalize(product.category().strip(), java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").equalsIgnoreCase("Micheladas");
    }

    private SaleReceipt.Line reservedProduct(OpenAccount account, String product) {
        return account == null ? null : account.lines().stream()
                .filter(line -> !isMichelada(line.product()) && line.product().id().equals(product))
                .findFirst().orElse(null);
    }

    private Map<String, Long> reservations(OpenAccount account) {
        var result = new LinkedHashMap<String, Long>();
        if (account == null) return result;
        for (var line : account.lines()) {
            String inventoryProduct = isMichelada(line.product())
                    ? line.beverage() == null ? null : line.beverage().id()
                    : line.product().id();
            if (inventoryProduct != null) {
                result.merge(inventoryProduct, line.quantity(), this::addQuantity);
            }
        }
        return result;
    }

    private record PreparedLine(Product product, long quantity, long unitPriceMinor,
                                String lineId, Boolean hasFruit, Product beverage) { }
    private record PreparedSale(List<PreparedLine> lines, Map<String, Long> inventoryQuantities,
                                long totalMinor) { }

    private PreparedSale prepareSale(List<ProductCommands.SaleLine> input, OpenAccount previous) {
        var productIds = new HashSet<String>();
        var lineIds = new HashSet<String>();
        var lines = new ArrayList<PreparedLine>();
        var inventoryQuantities = new LinkedHashMap<String, Long>();
        long total = 0;
        for (var item : input) {
            if (item == null) throw CatalogException.invalid("Revisa los productos de la venta.");
            uuid(item.productId());
            Product product = find(item.productId());
            version(product, item.expectedVersion());
            String selectedCategory = category(product.category());
            boolean michelada = isMichelada(product);
            Product beverage = null;
            String lineId = null;
            Boolean hasFruit = null;
            long amount = positiveQuantity(item.quantity());
            long price;
            if (michelada) {
                if (amount != 1 || item.lineId() == null || item.hasFruit() == null || item.unitPriceMinor() == null ||
                        item.unitPriceMinor() < 1 || item.unitPriceMinor() > 9_007_199_254_740_991L) {
                    throw CatalogException.invalid("Cada michelada necesita opciones, un precio válido y una línea independiente.");
                }
                uuid(item.lineId());
                if (!lineIds.add(item.lineId())) throw CatalogException.invalid("Cada michelada debe tener un identificador de línea único.");
                boolean previouslyReservedLine = previous != null && previous.lines().stream()
                        .anyMatch(line -> item.lineId().equals(line.lineId()) && isMichelada(line.product()));
                if (!product.active() && !previouslyReservedLine) throw CatalogException.invalid("El sabor de michelada no está disponible.");
                if (item.beverageId() == null) {
                    if (item.beverageVersion() != null) throw CatalogException.invalid("La versión de la bebida no es válida.");
                } else {
                    uuid(item.beverageId());
                    beverage = find(item.beverageId());
                    version(beverage, item.beverageVersion());
                    String beverageCategory = category(beverage.category());
                    String selectedBeverageId = beverage.id();
                    boolean previouslyReservedBeverage = previouslyReservedLine && previous.lines().stream()
                            .anyMatch(line -> item.lineId().equals(line.lineId()) && line.beverage() != null &&
                                    line.beverage().id().equals(selectedBeverageId));
                    boolean allowedBeverageCategory = CatalogCategories.isMicheladaBeverage(beverageCategory);
                    if (isMichelada(beverage) || (!allowedBeverageCategory && !previouslyReservedBeverage) ||
                            (!beverage.active() && !previouslyReservedBeverage)) {
                        throw CatalogException.invalid("Selecciona una bebida disponible de Cervezas o Bebidas sin alcohol - energizantes.");
                    }
                    inventoryQuantities.merge(beverage.id(), 1L, this::addQuantity);
                }
                lineId = item.lineId();
                hasFruit = item.hasFruit();
                price = item.unitPriceMinor();
            } else {
                if (item.lineId() != null || item.hasFruit() != null || item.beverageId() != null ||
                        item.beverageVersion() != null || item.unitPriceMinor() != null) {
                    throw CatalogException.invalid("Las opciones especiales solo se permiten en micheladas.");
                }
                if (!productIds.add(product.id())) throw CatalogException.invalid("Cada producto debe aparecer una sola vez en la venta.");
                if (CatalogCategories.requiresVolume(selectedCategory) && (product.packageKind() == null || product.volumeMl() == null)) {
                    throw CatalogException.invalid("Configura la presentación de " + product.name() + " antes de venderlo.");
                }
                SaleReceipt.Line old = reservedProduct(previous, product.id());
                Long savedPrice = old == null ? product.unitPriceMinor() : Long.valueOf(old.unitPriceMinor());
                if (savedPrice == null) throw CatalogException.invalid("Configura el precio por unidad de " + product.name() + " antes de venderlo.");
                price = savedPrice;
                inventoryQuantities.merge(product.id(), amount, this::addQuantity);
            }
            long subtotal;
            try { subtotal = Math.multiplyExact(price, amount); total = Math.addExact(total, subtotal); }
            catch (ArithmeticException overflow) { throw CatalogException.invalid("El total de la venta supera el rango permitido."); }
            if (total > 9_007_199_254_740_991L) throw CatalogException.invalid("El total de la venta supera el rango permitido.");
            lines.add(new PreparedLine(product, amount, price, lineId, hasFruit, beverage));
        }
        return new PreparedSale(List.copyOf(lines), inventoryQuantities, total);
    }

    private Map<String, Product> applyInventory(PreparedSale prepared, OpenAccount previous, boolean sale, long now) {
        var priorReservations = reservations(previous);
        var inventoryIds = new HashSet<String>(priorReservations.keySet());
        inventoryIds.addAll(prepared.inventoryQuantities().keySet());
        var updated = new LinkedHashMap<String, Product>();
        for (String id : inventoryIds) {
            Product before = find(id);
            long previouslyReserved = priorReservations.getOrDefault(id, 0L);
            long available = addQuantity(before.quantityRemaining(), previouslyReserved);
            long requested = prepared.inventoryQuantities().getOrDefault(id, 0L);
            if (available < requested) throw CatalogException.invalid("No hay existencias suficientes de " + before.name() + ".");
            long sold = sale ? addQuantity(before.quantitySold(), requested) : before.quantitySold();
            Product after = withStock(before, sold, available - requested);
            repository.save(after, false, now);
            updated.put(id, after);
        }
        return updated;
    }

    private List<SaleReceipt.Line> receiptLines(PreparedSale prepared, Map<String, Product> inventory) {
        return prepared.lines().stream().map(line -> {
            Product product = isMichelada(line.product()) ? line.product() : inventory.get(line.product().id());
            Product beverage = line.beverage() == null ? null : inventory.get(line.beverage().id());
            long subtotal = Math.multiplyExact(line.unitPriceMinor(), line.quantity());
            return new SaleReceipt.Line(product, line.quantity(), line.unitPriceMinor(), subtotal,
                    line.lineId(), line.hasFruit(), beverage);
        }).toList();
    }

    public synchronized OpenAccount saveAccount(ProductCommands.SaveAccount input, long administrator) {
        return saveAccount(input, administrator, null);
    }
    public synchronized OpenAccount saveAccount(ProductCommands.SaveAccount input, long administrator, String openedBy) {
        uuid(input.operationId());
        String method = payment(input.paymentMethod()), name = accountName(input.name());
        if (input.lines() == null || input.lines().isEmpty() || input.lines().size() > 100) throw CatalogException.invalid("Agrega entre 1 y 100 productos a la cuenta.");
        String hash = hash(json.writeValueAsString(List.of("SAVE_ACCOUNT", input, administrator)));
        return transaction.execute(status -> {
            OpenAccount replayed = replay(input.operationId(), hash, OpenAccount.class);
            if (replayed != null) return replayed;
            OpenAccount previous = input.accountId() == null ? null : account(input.accountId(), input.expectedVersion());
            if (previous == null && input.expectedVersion() != null) throw CatalogException.invalid("La versión de la cuenta no es válida.");
            long now = clock.millis();
            PreparedSale prepared = prepareSale(input.lines(), previous);
            Map<String, Product> inventory = applyInventory(prepared, previous, false, now);
            List<SaleReceipt.Line> lines = receiptLines(prepared, inventory);
            var result = new OpenAccount(previous == null ? UUID.randomUUID().toString() : previous.id(), previous == null ? 1 : previous.version() + 1,
                    method, name, prepared.totalMinor(), lines, previous == null ? now : previous.createdAt(), now,
                    previous == null ? openedBy : previous.openedBy());
            repository.account(result, previous == null, input.operationId(), administrator, hash, json.writeValueAsString(result), now);
            return result;
        });
    }
    private record SalesDay(long start, long end) {}
    private SalesDay salesDay(long now) {
        var zone = java.time.ZoneId.of("America/Bogota");
        var day = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        return new SalesDay(day.atStartOfDay(zone).toInstant().toEpochMilli(),
                day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli());
    }

    public synchronized void voidSale(String id, long admin, Long sellerId) {
        uuid(id);
        transaction.executeWithoutResult(status -> {
            long now = clock.millis();
            if (sellerId != null) {
                var day = salesDay(now);
                if (!repository.sellerSale(id, sellerId, day.start(), day.end()))
                    throw new CatalogException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Solo puedes anular tus ventas de hoy.");
            }
            if (!repository.voidSale(id, admin, now, sellerId))
                throw CatalogException.invalid("La venta ya fue anulada o no existe.");
            for (var item : repository.soldItems(id)) {
                Product before = repository.find(item.product()).orElseThrow(() ->
                        CatalogException.invalid("No se puede devolver el inventario porque un producto fue eliminado."));
                if (isMichelada(before) || before.quantitySold() < item.quantity())
                    throw CatalogException.invalid("Revisa el inventario de " + before.name() + " antes de anular.");
                repository.save(withStock(before, before.quantitySold() - item.quantity(),
                        addQuantity(before.quantityRemaining(), item.quantity())), false, now);
            }
        });
    }

    public SalesHistory sales(int page) { return sales(page, null); }
    public SalesHistory sales(int page, Long sellerId) {
        if (page < 0 || page > 1_000_000) throw CatalogException.invalid("La página de ventas no es válida.");
        var day = salesDay(clock.millis());
        var results = repository.sales(page, sellerId, day.start(), day.end());
        return new SalesHistory(results.stream().limit(20).map(value -> json.readValue(value, SaleReceipt.class)).toList(), page, results.size() > 20);
    }
    public Product find(String id) { uuid(id); return repository.find(id).orElseThrow(CatalogException::missing); }
    public byte[] image(String id) throws java.io.IOException { return images.read(find(id).imageId()); }

    public synchronized Product save(String id, ProductCommands.Save input, long administrator) throws Exception {
        uuid(input.operationId());
        String name = text(input.name(), 120, false), category = category(input.category());
        String packageKind = null;
        Integer volumeMl = null;
        if (CatalogCategories.requiresVolume(category)) {
            if (input.packageKind() == null || !List.of("MEDIA", "BOTELLA", "LITRO").contains(input.packageKind()) ||
                    input.volumeMl() == null || input.volumeMl() < 1 || input.volumeMl() > 10000) {
                throw CatalogException.invalid("Selecciona media, botella o litro e indica su contenido en ml (1 a 10000).");
            }
            packageKind = input.packageKind(); volumeMl = input.volumeMl();
        } else if (category.equals("Cócteles") || category.equals("Bebidas preparadas mezclas")) {
            if (input.packageKind() != null && !List.of("VASO", "COPA").contains(input.packageKind())) throw CatalogException.invalid("Selecciona vaso o copa.");
            packageKind = input.packageKind();
        } else {
            if (input.packageKind() != null && !List.of("MEDIA", "BOTELLA", "LITRO").contains(input.packageKind())) throw CatalogException.invalid("Presentación inválida.");
            if (input.volumeMl() != null && (input.volumeMl() < 1 || input.volumeMl() > 10000)) throw CatalogException.invalid("Indica un contenido en ml entre 1 y 10000.");
            packageKind = input.packageKind(); volumeMl = input.volumeMl();
        }
        final String selectedPackage = packageKind;
        final Integer selectedVolume = volumeMl;
        Long unit = price(input.unitPrice()), shot = price(input.shotPrice());
        if (category.equals("Micheladas") && (unit != null || shot != null)) throw CatalogException.invalid("Las micheladas no tienen un precio fijo.");
        if (unit == null && shot == null && !category.equalsIgnoreCase("Micheladas")) throw CatalogException.invalid("Configura al menos un precio por unidad o shot.");
        if (input.active() == null) throw CatalogException.invalid("Selecciona el estado del producto.");
        if (input.imageBase64() != null && input.removeImage()) throw CatalogException.invalid("No se puede agregar y quitar la imagen a la vez.");
        if (id != null) uuid(id);
        String hash = hash(json.writeValueAsString(List.of("SAVE", id == null ? "" : id, json.writeValueAsString(input))));
        var writtenImage = new AtomicReference<String>();
        try {
            return transaction.execute(status -> {
                Product previousResult = replay(input.operationId(), hash);
                if (previousResult != null) return previousResult;
                Product before = id == null ? null : find(id);
                version(before, input.expectedVersion());
                String image = before == null ? null : before.imageId();
                if (input.removeImage()) image = null;
                if (input.imageBase64() != null) {
                    try { image = images.store(images.normalize(input.imageBase64())); }
                    catch (java.io.IOException exception) { throw new java.io.UncheckedIOException(exception); }
                    writtenImage.set(image);
                }
                Product after = new Product(id == null ? UUID.randomUUID().toString() : id, name, category, input.active(),
                        before == null ? 1 : before.version() + 1, unit, shot, image,
                        category.equals("Micheladas") ? 0 : quantity(input.quantitySold(), before == null ? 0 : before.quantitySold()),
                        category.equals("Micheladas") ? 0 : quantity(input.quantityRemaining(), before == null ? 0 : before.quantityRemaining()),
                        selectedPackage, selectedVolume);
                repository.save(after, before == null, clock.millis());
                repository.audit(input.operationId(), after.id(), administrator, before == null ? "CREATE" : "UPDATE", hash,
                        before == null ? null : json.writeValueAsString(before), json.writeValueAsString(after), clock.millis());
                return after;
            });
        } catch (Exception failure) {
            if (writtenImage.get() != null) {
                try {
                    // Si el resultado del commit es incierto, conservar el archivo es más seguro.
                    if (!repository.imageReferenced(writtenImage.get())) images.discard(writtenImage.get());
                } catch (Exception cleanup) { failure.addSuppressed(cleanup); }
            }
            throw failure;
        }
    }

    public synchronized Product status(String id, ProductCommands.Status input, long administrator) {
        uuid(id); uuid(input.operationId());
        if (input.active() == null) throw CatalogException.invalid("Selecciona el estado del producto.");
        String hash = hash(json.writeValueAsString(List.of("STATUS", id, input)));
        return transaction.execute(status -> {
            Product previousResult = replay(input.operationId(), hash);
            if (previousResult != null) return previousResult;
            Product before = find(id);
            version(before, input.expectedVersion());
            Product after = new Product(id, before.name(), before.category(), input.active(), before.version() + 1,
                    before.unitPriceMinor(), before.shotPriceMinor(), before.imageId(), before.quantitySold(), before.quantityRemaining(), before.packageKind(), before.volumeMl());
            repository.save(after, false, clock.millis());
            repository.audit(input.operationId(), id, administrator, "STATUS", hash, json.writeValueAsString(before),
                    json.writeValueAsString(after), clock.millis());
            return after;
        });
    }

    public synchronized Product delete(String id, ProductCommands.Delete input, long administrator) {
        uuid(id); uuid(input.operationId());
        String hash = hash(json.writeValueAsString(List.of("DELETE", id, input)));
        return transaction.execute(status -> {
            Product previousResult = replay(input.operationId(), hash);
            if (previousResult != null) return previousResult;
            Product before = find(id);
            version(before, input.expectedVersion());
            if (accounts().stream().anyMatch(account -> reserved(account, id) != null || reservations(account).containsKey(id))) {
                throw CatalogException.invalid("El producto está reservado en una cuenta abierta. Cierra esa cuenta antes de eliminarlo.");
            }
            repository.delete(input.operationId(), id, administrator, hash, json.writeValueAsString(before), clock.millis());
            return before;
        });
    }

    public synchronized Product restock(String id, ProductCommands.Restock input, long administrator) {
        return restock(id, input, administrator, null);
    }
    public synchronized Product restock(String id, ProductCommands.Restock input, long administrator, String performedBy) {
        uuid(id); uuid(input.operationId());
        long amount = positiveQuantity(input.quantity());
        String hash = hash(json.writeValueAsString(List.of("RESTOCK", id, input)));
        return transaction.execute(status -> {
            Product previousResult = replay(input.operationId(), hash);
            if (previousResult != null) return previousResult;
            Product before = find(id);
            if (isMichelada(before)) throw CatalogException.invalid("Los sabores de michelada no tienen existencias propias.");
            version(before, input.expectedVersion());
            Product after = withStock(before, before.quantitySold(), addQuantity(before.quantityRemaining(), amount));
            repository.save(after, false, clock.millis());
            repository.movement(input.operationId(), id, null, administrator, "RESTOCK", amount, hash,
                    json.writeValueAsString(before), json.writeValueAsString(after), clock.millis(), performedBy);
            return after;
        });
    }

    public synchronized SaleReceipt checkout(ProductCommands.Checkout input, long administrator) {
        return checkout(input, administrator, null);
    }
    public synchronized SaleReceipt checkout(ProductCommands.Checkout input, long administrator, String performedBy) {
        return checkout(input, administrator, performedBy, null);
    }
    public synchronized SaleReceipt checkout(ProductCommands.Checkout input, long administrator, String performedBy, Long sellerId) {
        uuid(input.operationId());
        String method = payment(input.paymentMethod()), name = accountName(input.accountName());
        if (input.lines() == null || input.lines().isEmpty() || input.lines().size() > 100) {
            throw CatalogException.invalid("Agrega entre 1 y 100 productos a la venta.");
        }
        String hash = hash(json.writeValueAsString(List.of("CHECKOUT", input)));
        return transaction.execute(status -> {
            SaleReceipt previousResult = replay(input.operationId(), hash, SaleReceipt.class);
            if (previousResult != null) return previousResult;
            OpenAccount open = input.accountId() == null ? null : account(input.accountId(), input.accountVersion());
            if (open == null && input.accountVersion() != null) throw CatalogException.invalid("La versión de la cuenta no es válida.");
            PreparedSale prepared = prepareSale(input.lines(), open);
            long now = clock.millis();
            var beforeInventory = new LinkedHashMap<String, Product>();
            var inventoryIds = new HashSet<String>(reservations(open).keySet());
            inventoryIds.addAll(prepared.inventoryQuantities().keySet());
            for (String id : inventoryIds) beforeInventory.put(id, find(id));
            Map<String, Product> inventory = applyInventory(prepared, open, true, now);
            List<SaleReceipt.Line> lines = receiptLines(prepared, inventory);
            var receipt = new SaleReceipt(input.operationId(), prepared.totalMinor(), lines, now, method, name, open == null ? null : open.id(), performedBy);
            repository.sale(input.operationId(), administrator, hash, prepared.totalMinor(), json.writeValueAsString(receipt), now, sellerId);
            if (open != null) repository.closeAccount(open.id(), open.version(), receipt.id(), now);
            for (var reservation : prepared.inventoryQuantities().entrySet()) {
                Product after = inventory.get(reservation.getKey());
                repository.movement(input.operationId(), after.id(), receipt.id(), administrator, "SALE", reservation.getValue(), hash,
                        json.writeValueAsString(beforeInventory.get(after.id())), json.writeValueAsString(after), now, performedBy);
            }
            return receipt;
        });
    }

    private Product withStock(Product before, long sold, long remaining) {
        return new Product(before.id(), before.name(), before.category(), before.active(), before.version() + 1,
                before.unitPriceMinor(), before.shotPriceMinor(), before.imageId(), sold, remaining, before.packageKind(), before.volumeMl());
    }

    private long positiveQuantity(BigDecimal value) {
        try {
            long amount = value == null ? 0 : value.longValueExact();
            if (amount < 1 || amount > 9_007_199_254_740_991L) throw new ArithmeticException();
            return amount;
        } catch (ArithmeticException invalid) { throw CatalogException.invalid("Indica una cantidad entera mayor que cero dentro del rango permitido."); }
    }

    private long addQuantity(long current, long amount) {
        if (current > 9_007_199_254_740_991L - amount) throw CatalogException.invalid("La cantidad supera el rango permitido.");
        return current + amount;
    }

    private Product replay(String id, String hash) { return replay(id, hash, Product.class); }

    private <T> T replay(String id, String hash, Class<T> type) {
        var operation = repository.operation(id);
        if (operation.isEmpty()) return null;
        if (!operation.get().hash().equals(hash)) throw new CatalogException(HttpStatus.CONFLICT, "OPERATION_CONFLICT", "Este guardado ya se utilizó con otros datos. Vuelve a abrir el formulario.");
        return json.readValue(operation.get().result(), type);
    }

    private void version(Product before, Integer expected) {
        if (before == null ? expected != null : expected == null || before.version() != expected) {
            throw new CatalogException(HttpStatus.CONFLICT, "VERSION_CONFLICT", "El producto cambió en otra ventana. Actualiza el catálogo antes de editarlo.");
        }
    }

    private String text(String value, int limit, boolean optional) {
        String normalized = value == null ? "" : value.strip();
        if ((!optional && normalized.isEmpty()) || normalized.length() > limit || normalized.codePoints().anyMatch(Character::isISOControl)) {
            throw CatalogException.invalid("Revisa el nombre (máximo 120 caracteres) y la categoría (máximo 60).");
        }
        return normalized;
    }

    private long quantity(Long value, long previous) {
        if (value == null) return previous;
        if (value < 0 || value > 9_007_199_254_740_991L) {
            throw CatalogException.invalid("Las cantidades deben ser números enteros no negativos dentro del rango permitido.");
        }
        return value;
    }

    private Long price(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            String normalized = value.strip().replace(',', '.');
            if (normalized.length() > 24) throw new IllegalArgumentException();
            if (!normalized.matches("[0-9]+(\\.[0-9]{1,2})?")) throw new IllegalArgumentException();
            long minor = new BigDecimal(normalized).setScale(2, RoundingMode.UNNECESSARY).movePointRight(2).longValueExact();
            if (minor > 9_007_199_254_740_991L) throw new IllegalArgumentException();
            return minor;
        } catch (IllegalArgumentException | ArithmeticException exception) {
            throw CatalogException.invalid("Los precios deben ser importes no negativos con hasta dos decimales, sin separadores de miles.");
        }
    }

    private void uuid(String value) {
        if (value == null || !value.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")) throw CatalogException.invalid("Identificador de operación o producto inválido.");
    }

    private String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException exception) { throw new IllegalStateException(exception); }
    }
}
