package com.appbarpos;

import static org.assertj.core.api.Assertions.assertThat;
import com.appbarpos.infrastructure.database.DatabaseConfiguration;
import com.appbarpos.infrastructure.storage.AppDataPaths;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import java.nio.file.Path;

class SellerMigrationTest {
    @TempDir Path root;
    @Test void preservesExistingSeller() throws Exception {
        try (var source = new DatabaseConfiguration().dataSource(new AppDataPaths(root.toString()))) {
            Flyway.configure().dataSource(source).locations("classpath:db/migration").target("12").load().migrate();
            var jdbc = new JdbcTemplate(source);
            jdbc.update("INSERT INTO seller_access(id,username,pin_hash,credential_version) VALUES(1,'Vendedor','hash',4)");
            Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
            assertThat(jdbc.queryForMap("SELECT username, pin_hash, credential_version FROM sellers WHERE id=1"))
                    .containsEntry("username", "Vendedor").containsEntry("pin_hash", "hash").containsEntry("credential_version", 4);
        }
    }
}
