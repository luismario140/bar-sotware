package com.appbarpos;

import static org.assertj.core.api.Assertions.assertThat;

import com.appbarpos.catalog.api.ProductCommands;
import com.appbarpos.catalog.domain.Product;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(classes = AppBarPosApplication.class,
        properties = "logging.file.name=${java.io.tmpdir}/AppBarPOS-tests/catalog.log",
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CatalogApiIntegrationTest {
    static final String TOKEN = UUID.randomUUID().toString();
    static final Path DATA = temporaryDirectory();
    @Value("${local.server.port}") int port;
    final JsonMapper json = JsonMapper.builder().build();

    @Test void previousReceiptWithoutUsernameRemainsReadable() {
        var old = json.readValue("{\"id\":\"old\",\"totalMinor\":0,\"lines\":[],\"occurredAt\":0,\"paymentMethod\":\"EFECTIVO\",\"accountName\":null,\"accountId\":null}", com.appbarpos.catalog.domain.SaleReceipt.class);
        assertThat(old.performedBy()).isNull();
        var oldAccount = json.readValue("{\"id\":\"old\",\"version\":1,\"paymentMethod\":\"EFECTIVO\",\"name\":null,\"totalMinor\":0,\"lines\":[],\"createdAt\":0,\"updatedAt\":0}", com.appbarpos.catalog.domain.OpenAccount.class);
        assertThat(oldAccount.openedBy()).isNull();
    }

    static Path temporaryDirectory() {
        try { return Files.createTempDirectory("appbarpos-catalog-api-"); }
        catch (java.io.IOException failure) { throw new java.io.UncheckedIOException(failure); }
    }
    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("appbarpos.data-dir", DATA::toString);
        registry.add("appbarpos.api-token", () -> TOKEN);
    }

    @Test
    void catalogAndImagesRequireSessionAndReturnConsistentData() throws Exception {
        try (var client = HttpClient.newBuilder().cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build()) {
            assertThat(send(client, "GET", "/api/products", null).statusCode()).isEqualTo(401);
            var setup = send(client, "POST", "/api/auth/setup", "{\"username\":\"catalog-api-test\",\"pin\":\"0012\",\"recoveryEmail\":\"admin@example.com\"}");
            assertThat(setup.statusCode()).isEqualTo(201);
            var fixed = java.util.List.of("Micheladas", "Cervezas", "Bebidas sin alcohol - energizantes");
            var categories = json.readValue(send(client, "GET", "/api/products/categories", null).body(), String[].class);
            assertThat(categories).containsExactlyInAnyOrderElementsOf(fixed);
            for (String name : fixed) {
                String body = json.writeValueAsString(java.util.Map.of("name", name));
                assertThat(send(client, "POST", "/api/products/categories/delete", body).statusCode()).isEqualTo(400);
                assertThat(send(client, "POST", "/api/products/categories", body).statusCode()).isEqualTo(400);
            }
            assertThat(send(client, "POST", "/api/products/categories", "{\"name\":\"Bebidas de la casa\"}").statusCode()).isEqualTo(200);
            assertThat(send(client, "POST", "/api/products/categories", "{\"name\":\"cervezas\"}").statusCode()).isEqualTo(400);
            String custom = "{\"name\":\"Categoría temporal\"}";
            assertThat(send(client, "POST", "/api/products/categories", custom).statusCode()).isEqualTo(200);
            assertThat(send(client, "POST", "/api/products/categories/delete", custom).statusCode()).isEqualTo(200);
            assertThat(send(client, "GET", "/api/products", null).body()).isEqualTo("[]");
            var command = new ProductCommands.Save(UUID.randomUUID().toString(), null, "Mi producto", "Bebidas de la casa", true, "5000,50", null, CatalogServiceTest.png(8, 8), false);
            var created = send(client, "POST", "/api/products", json.writeValueAsString(command));
            assertThat(created.statusCode()).isEqualTo(201);
            Product product = json.readValue(created.body(), Product.class);
            assertThat(send(client, "GET", "/api/products/appearance", null).body()).contains("AppBarPOS");
            String appearance = "{\"primary\":\"#aa1100\",\"sidebar\":\"#151515\",\"logo\":null,\"name\":\"  Bar Central  \"}";
            assertThat(send(client, "POST", "/api/products/appearance", appearance).statusCode()).isEqualTo(200);
            assertThat(send(client, "GET", "/api/products/appearance", null).body()).contains("#aa1100", "\"name\":\"Bar Central\"");
            assertThat(send(client, "POST", "/api/products/appearance", appearance.replace("Bar Central", "")).statusCode()).isEqualTo(400);
            var flavorResponse = send(client, "POST", "/api/products", json.writeValueAsString(new ProductCommands.Save(
                    UUID.randomUUID().toString(), null, "Mango", "Micheladas", true, null, null, null, false, 0L, 0L)));
            assertThat(flavorResponse.statusCode()).isEqualTo(201);
            Product flavor = json.readValue(flavorResponse.body(), Product.class);
            var beverageResponse = send(client, "POST", "/api/products", json.writeValueAsString(new ProductCommands.Save(
                    UUID.randomUUID().toString(), null, "Bebida de prueba", "Cervezas", true, "5000", null, null, false, 0L, 1L)));
            assertThat(beverageResponse.statusCode()).isEqualTo(201);
            Product beverage = json.readValue(beverageResponse.body(), Product.class);
            assertThat(send(client, "POST", "/api/products/categories/delete", "{\"name\":\"Bebidas de la casa\"}").statusCode()).isEqualTo(400);
            assertThat(product.unitPriceMinor()).isEqualTo(500050);
            assertThat(send(client, "POST", "/api/products", json.writeValueAsString(command)).body()).isEqualTo(created.body());
            assertThat(json.readValue(send(client, "GET", "/api/products", null).body(), Product[].class)).hasSize(3);
            var imageRequest = request("/api/products/" + product.id() + "/image").GET().build();
            var image = client.send(imageRequest, HttpResponse.BodyHandlers.ofByteArray());
            assertThat(image.statusCode()).isEqualTo(200);
            assertThat(image.headers().firstValue("Content-Type")).contains("image/png");
            assertThat(image.headers().firstValue("X-Content-Type-Options")).contains("nosniff");
            assertThat(javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(image.body())).getWidth()).isEqualTo(8);
            String operation = UUID.randomUUID().toString();
            String restock = json.writeValueAsString(new ProductCommands.Restock(operation, 1, new java.math.BigDecimal("4")));
            var stocked = send(client, "POST", "/api/products/" + product.id() + "/restock", restock);
            assertThat(stocked.statusCode()).isEqualTo(200);
            assertThat(json.readValue(stocked.body(), Product.class).quantityRemaining()).isEqualTo(4);
            var history = send(client, "GET", "/api/products/inventory-movements", null);
            assertThat(history.statusCode()).isEqualTo(200);
            assertThat(history.body()).contains("RESTOCK", "catalog-api-test", "Mi producto");
            var entries = send(client, "GET", "/api/products/inventory-movements?kind=RESTOCK", null);
            assertThat(entries.statusCode()).isEqualTo(200);
            assertThat(entries.body()).contains("RESTOCK", "Mi producto");
            var earlier = send(client, "GET", "/api/products/inventory-movements?kind=RESTOCK&beforeTime=0&beforeId=00000000-0000-0000-0000-000000000000", null);
            assertThat(earlier.statusCode()).isEqualTo(200);
            assertThat(earlier.body()).isEqualTo("[]");
            assertThat(send(client, "GET", "/api/products/inventory-movements?kind=RESTOCK&beforeTime=0", null).statusCode()).isEqualTo(400);
            assertThat(send(client, "POST", "/api/auth/seller", "{\"username\":\"Vendedor\",\"pin\":\"1010\"}").statusCode()).isEqualTo(204);
            try (var seller = HttpClient.newBuilder().cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build()) {
                var sellerLogin = send(seller, "POST", "/api/auth/login", "{\"username\":\"Vendedor\",\"pin\":\"1010\"}");
                assertThat(sellerLogin.statusCode()).isEqualTo(200);
                assertThat(sellerLogin.body()).contains("SELLER");
                assertThat(send(seller, "GET", "/api/products", null).statusCode()).isEqualTo(200);
                assertThat(send(seller, "GET", "/api/products/inventory-movements", null).statusCode()).isEqualTo(403);
                assertThat(send(seller, "POST", "/api/products/" + product.id() + "/restock", restock).statusCode()).isEqualTo(403);
                assertThat(send(seller, "POST", "/api/products", json.writeValueAsString(command)).statusCode()).isEqualTo(403);
                assertThat(send(seller, "POST", "/api/auth/seller", "{\"username\":\"otro\",\"pin\":\"1234\"}").statusCode()).isEqualTo(403);
                assertThat(send(seller, "GET", "/api/auth/sellers", null).statusCode()).isEqualTo(403);
                assertThat(send(seller, "POST", "/api/auth/seller-disable", "{\"username\":\"Vendedor\"}").statusCode()).isEqualTo(403);
                assertThat(send(seller, "GET", "/api/backups", null).statusCode()).isEqualTo(403);
                String sellerSale = json.writeValueAsString(new ProductCommands.Checkout(UUID.randomUUID().toString(), java.util.List.of(new ProductCommands.SaleLine(product.id(), 2, java.math.BigDecimal.ONE))));
                var sellerReceipt = send(seller, "POST", "/api/products/sales", sellerSale);
                assertThat(sellerReceipt.statusCode()).isEqualTo(200);
                assertThat(sellerReceipt.body()).contains("\"performedBy\":\"Vendedor\"");
                var micheladaSale = new ProductCommands.Checkout(UUID.randomUUID().toString(), java.util.List.of(
                        new ProductCommands.SaleLine(flavor.id(), flavor.version(), java.math.BigDecimal.ONE, UUID.randomUUID().toString(),
                                true, beverage.id(), beverage.version(), 1_200_000L),
                        new ProductCommands.SaleLine(flavor.id(), flavor.version(), java.math.BigDecimal.ONE, UUID.randomUUID().toString(),
                                false, null, null, 800_000L)));
                var sellerMicheladaReceipt = send(seller, "POST", "/api/products/sales", json.writeValueAsString(micheladaSale));
                assertThat(sellerMicheladaReceipt.statusCode()).as(sellerMicheladaReceipt.body()).isEqualTo(200);
                var savedMichelada = json.readValue(sellerMicheladaReceipt.body(), com.appbarpos.catalog.domain.SaleReceipt.class);
                assertThat(savedMichelada.lines().getFirst().hasFruit()).isTrue();
                assertThat(savedMichelada.lines().getFirst().beverage().name()).isEqualTo("Bebida de prueba");
                assertThat(savedMichelada.lines().getFirst().unitPriceMinor()).isEqualTo(1_200_000);
                assertThat(savedMichelada.lines().getLast().beverage()).isNull();
                assertThat(savedMichelada.lines().getLast().hasFruit()).isFalse();
                assertThat(savedMichelada.lines().getLast().unitPriceMinor()).isEqualTo(800_000);
                assertThat(savedMichelada.totalMinor()).isEqualTo(2_000_000);
                var own = send(seller, "GET", "/api/products/sales?page=0", null);
                assertThat(own.statusCode()).isEqualTo(200);
                assertThat(own.body()).contains(savedMichelada.id());
                String voidPath = "/api/products/sales/" + savedMichelada.id() + "/void";
                assertThat(send(seller, "POST", "/api/products/appearance", "{}").statusCode()).isEqualTo(403);
                assertThat(send(seller, "POST", "/api/auth/seller-delete", "{}").statusCode()).isEqualTo(403);
                assertThat(json.readValue(send(seller, "GET", "/api/products", null).body(), Product[].class))
                        .filteredOn(value -> value.id().equals(beverage.id())).singleElement()
                        .satisfies(value -> assertThat(value.quantityRemaining()).isZero());
                assertThat(json.readValue(send(seller, "GET", "/api/products", null).body(), Product[].class))
                        .filteredOn(value -> value.id().equals(flavor.id())).singleElement()
                        .satisfies(value -> assertThat(value.quantityRemaining()).isZero());
                assertThat(send(client, "POST", "/api/auth/seller", "{\"username\":\"Vendedor\",\"pin\":\"2020\"}").statusCode()).isEqualTo(409);
                assertThat(send(client, "POST", "/api/auth/seller", "{\"username\":\"Segundo\",\"pin\":\"2020\"}").statusCode()).isEqualTo(204);
                assertThat(send(seller, "GET", "/api/products", null).statusCode()).isEqualTo(200);
                try (var second = HttpClient.newBuilder().cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build()) {
                    assertThat(send(second, "POST", "/api/auth/login", "{\"username\":\"Segundo\",\"pin\":\"2020\"}").statusCode()).isEqualTo(200);
                    assertThat(send(client, "POST", "/api/auth/seller-disable", "{\"username\":\"Vendedor\"}").statusCode()).isEqualTo(204);
                    assertThat(send(seller, "GET", "/api/products", null).statusCode()).isEqualTo(401);
                    assertThat(send(seller, "POST", "/api/auth/login", "{\"username\":\"Vendedor\",\"pin\":\"1010\"}").statusCode()).isEqualTo(401);
                    assertThat(send(second, "GET", "/api/products", null).statusCode()).isEqualTo(200);
                    var others = send(second, "GET", "/api/products/sales", null);
                    assertThat(others.statusCode()).isEqualTo(200);
                    assertThat(others.body()).doesNotContain(savedMichelada.id());
                    assertThat(send(second, "POST", voidPath, "{}").statusCode()).isEqualTo(403);
                    assertThat(send(client, "GET", "/api/auth/sellers", null).body()).contains("\"active\":false", "Vendedor", "Segundo");
                    assertThat(send(second, "POST", "/api/auth/seller-enable", "{\"username\":\"Vendedor\"}").statusCode()).isEqualTo(403);
                    assertThat(send(client, "POST", "/api/auth/seller-enable", "{\"username\":\"Vendedor\"}").statusCode()).isEqualTo(204);
                    assertThat(send(seller, "POST", "/api/auth/login", "{\"username\":\"Vendedor\",\"pin\":\"1010\"}").statusCode()).isEqualTo(200);
                }
                assertThat(send(seller, "POST", voidPath, "{}").statusCode()).isEqualTo(204);
                assertThat(send(seller, "POST", voidPath, "{}").statusCode()).isEqualTo(400);
                assertThat(send(seller, "GET", "/api/products/sales", null).body()).doesNotContain(savedMichelada.id());
                assertThat(json.readValue(send(client, "GET", "/api/products", null).body(), Product[].class))
                        .filteredOn(value -> value.id().equals(beverage.id())).singleElement()
                        .satisfies(value -> assertThat(value.quantityRemaining()).isEqualTo(1));
            }
            String target = "{\"username\":\"Vendedor\"}";
            assertThat(send(client, "POST", "/api/auth/seller-delete", target).statusCode()).isEqualTo(409);
            assertThat(send(client, "POST", "/api/auth/seller-disable", target).statusCode()).isEqualTo(204);
            assertThat(send(client, "POST", "/api/auth/seller-delete", target).statusCode()).isEqualTo(204);
            assertThat(send(client, "GET", "/api/auth/sellers", null).body()).doesNotContain("Vendedor");
            Product currentFlavor = java.util.Arrays.stream(json.readValue(send(client, "GET", "/api/products", null).body(), Product[].class))
                    .filter(value -> value.id().equals(flavor.id())).findFirst().orElseThrow();
            Product currentBeverage = java.util.Arrays.stream(json.readValue(send(client, "GET", "/api/products", null).body(), Product[].class))
                    .filter(value -> value.id().equals(beverage.id())).findFirst().orElseThrow();
            assertThat(send(client, "DELETE", "/api/products/" + flavor.id(),
                    json.writeValueAsString(new ProductCommands.Delete(UUID.randomUUID().toString(), currentFlavor.version()))).statusCode()).isEqualTo(200);
            assertThat(send(client, "DELETE", "/api/products/" + beverage.id(),
                    json.writeValueAsString(new ProductCommands.Delete(UUID.randomUUID().toString(), currentBeverage.version()))).statusCode()).isEqualTo(200);
            String checkout = json.writeValueAsString(new ProductCommands.Checkout(UUID.randomUUID().toString(), java.util.List.of(
                    new ProductCommands.SaleLine(product.id(), 3, new java.math.BigDecimal("2")))));
            var sale = send(client, "POST", "/api/products/sales", checkout);
            assertThat(sale.statusCode()).isEqualTo(200);
            var receipt = json.readValue(sale.body(), com.appbarpos.catalog.domain.SaleReceipt.class);
            assertThat(receipt.totalMinor()).isEqualTo(1000100);
            assertThat(receipt.lines().getFirst().product().quantityRemaining()).isEqualTo(1);
            assertThat(receipt.lines().getFirst().product().quantitySold()).isEqualTo(3);
            assertThat(send(client, "POST", "/api/products/sales", checkout).body()).isEqualTo(sale.body());
            assertThat(send(client, "POST", "/api/products/" + product.id() + "/status",
                    json.writeValueAsString(new ProductCommands.Status(UUID.randomUUID().toString(), 4, false))).statusCode()).isEqualTo(200);
            String deletion = json.writeValueAsString(new ProductCommands.Delete(UUID.randomUUID().toString(), 5));
            assertThat(send(client, "DELETE", "/api/products/" + product.id(), deletion).statusCode()).isEqualTo(200);
            assertThat(send(client, "DELETE", "/api/products/" + product.id(), deletion).statusCode()).isEqualTo(200);
            assertThat(send(client, "GET", "/api/products", null).body()).isEqualTo("[]");
            var savedSales = send(client, "GET", "/api/products/sales?page=0", null);
            assertThat(savedSales.statusCode()).isEqualTo(200);
            assertThat(json.readValue(savedSales.body(), com.appbarpos.catalog.domain.SalesHistory.class).sales()).contains(receipt);
            assertThat(send(client, "GET", "/api/products/sales?page=-1", null).statusCode()).isEqualTo(400);
            send(client, "POST", "/api/auth/logout", null);
            assertThat(send(client, "GET", "/api/products/sales", null).statusCode()).isEqualTo(401);
            assertThat(send(client, "POST", "/api/products/sales", checkout).statusCode()).isEqualTo(401);
            assertThat(send(client, "POST", "/api/products/" + product.id() + "/restock", restock).statusCode()).isEqualTo(401);
            assertThat(send(client, "DELETE", "/api/products/" + product.id(), deletion).statusCode()).isEqualTo(401);
            assertThat(send(client, "GET", "/api/products/" + product.id() + "/image", null).statusCode()).isEqualTo(401);
        }
    }

    HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).header("X-AppBarPOS-Token", TOKEN);
    }
    HttpResponse<String> send(HttpClient client, String method, String path, String body) throws Exception {
        var builder = request(path);
        if (body != null) builder.header("Content-Type", "application/json");
        builder.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
