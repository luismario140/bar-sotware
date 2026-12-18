package com.appbarpos.catalog.api;

import com.appbarpos.auth.application.AuthSessions;
import com.appbarpos.catalog.application.ProductService;
import com.appbarpos.catalog.domain.Product;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/products")
public class ProductController {
    private final ProductService service;
    private final AuthSessions sessions;
    public ProductController(ProductService service, AuthSessions sessions) { this.service = service; this.sessions = sessions; }

    @GetMapping
    public List<Product> list() { return service.list(); }
    @GetMapping("/inventory-movements")
    public List<com.appbarpos.catalog.repository.ProductRepository.InventoryMovement> inventoryMovements(HttpServletRequest request, @RequestParam(required = false) String kind, @RequestParam(required = false) Long beforeTime, @RequestParam(required = false) String beforeId) {
        sessions.require(request);
        if (kind == null && beforeTime == null && beforeId == null) return service.inventoryMovements();
        if (!("RESTOCK".equals(kind) || "SALE".equals(kind)) || (beforeTime == null) != (beforeId == null) || (beforeTime != null && (beforeTime < 0 || !beforeId.matches("[0-9a-f-]{36}")))) throw com.appbarpos.catalog.application.CatalogException.invalid("Consulta de movimientos inválida.");
        return service.inventoryMovements(kind, beforeTime, beforeId);
    }
    @GetMapping("/categories")
    public List<String> categories() { return service.categories(); }
    @PostMapping("/categories")
    public List<String> createCategory(@RequestBody CategoryRequest input, HttpServletRequest request) {
        sessions.require(request);
        service.createCategory(input.name());
        return service.categories();
    }
    @PostMapping("/categories/delete")
    public List<String> deleteCategory(@RequestBody CategoryRequest input, HttpServletRequest request) {
        sessions.require(request);
        return service.deleteCategory(input.name());
    }
    public record CategoryRequest(String name) { }
    @PostMapping
    public ResponseEntity<Product> create(@RequestBody ProductCommands.Save input, HttpServletRequest request) throws Exception {
        return ResponseEntity.status(201).body(service.save(null, input, sessions.require(request).id()));
    }
    @PutMapping("/{id}")
    public Product update(@PathVariable String id, @RequestBody ProductCommands.Save input, HttpServletRequest request) throws Exception {
        return service.save(id, input, sessions.require(request).id());
    }
    @PostMapping("/{id}/status")
    public Product status(@PathVariable String id, @RequestBody ProductCommands.Status input, HttpServletRequest request) {
        return service.status(id, input, sessions.require(request).id());
    }
    @DeleteMapping("/{id}")
    public Product delete(@PathVariable String id, @RequestBody ProductCommands.Delete input, HttpServletRequest request) {
        return service.delete(id, input, sessions.require(request).id());
    }
    @PostMapping("/{id}/restock")
    public Product restock(@PathVariable String id, @RequestBody ProductCommands.Restock input, HttpServletRequest request) {
        return service.restock(id, input, sessions.require(request).id(), sessions.username(request));
    }
    @PostMapping("/sales")
    public com.appbarpos.catalog.domain.SaleReceipt checkout(@RequestBody ProductCommands.Checkout input, HttpServletRequest request) {
        var admin = sessions.require(request);
        var seller = sessions.currentSeller(request);
        return service.checkout(input, admin.id(), seller.isPresent() ? seller.get().username() : admin.username(),
                seller.isPresent() ? seller.get().id() : null);
    }
    @PostMapping("/sales/{id}/void")
    public ResponseEntity<Void> voidSale(@PathVariable String id, HttpServletRequest request) {
        var seller = sessions.currentSeller(request);
        service.voidSale(id, sessions.require(request).id(), seller.isPresent() ? seller.get().id() : null);
        return ResponseEntity.noContent().build();
    }
    @GetMapping("/sales")
    public com.appbarpos.catalog.domain.SalesHistory sales(@RequestParam(defaultValue = "0") int page, HttpServletRequest request) {
        var seller = sessions.currentSeller(request);
        sessions.require(request);
        return service.sales(page, seller.isPresent() ? seller.get().id() : null);
    }
    @GetMapping("/accounts")
    public List<com.appbarpos.catalog.domain.OpenAccount> accounts() { return service.accounts(); }
    @PostMapping("/accounts")
    public com.appbarpos.catalog.domain.OpenAccount saveAccount(@RequestBody ProductCommands.SaveAccount input, HttpServletRequest request) {
        return service.saveAccount(input, sessions.require(request).id(), sessions.username(request));
    }
    @GetMapping("/accounts/cancellations")
    public List<com.appbarpos.catalog.domain.AccountCancellation> cancellations() { return service.cancellations(); }
    @PostMapping("/accounts/cancel")
    public com.appbarpos.catalog.domain.AccountCancellation cancelAccount(@RequestBody ProductCommands.CancelAccount input, HttpServletRequest request) {
        return service.cancelAccount(input, sessions.require(request).id());
    }
    @GetMapping("/{id}/image")
    public ResponseEntity<byte[]> image(@PathVariable String id) throws java.io.IOException {
        return ResponseEntity.ok().header("Cache-Control", "no-store").header("X-Content-Type-Options", "nosniff")
                .header("Content-Type", "image/png").body(service.image(id));
    }
}
