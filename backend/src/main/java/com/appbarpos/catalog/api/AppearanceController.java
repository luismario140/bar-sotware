package com.appbarpos.catalog.api;

import com.appbarpos.catalog.application.CatalogException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/products/appearance")
public class AppearanceController {
    private final JdbcTemplate jdbc;
    public AppearanceController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record Appearance(String logo, String primary, String sidebar, String name) {}

    @GetMapping
    public Appearance read() {
        return jdbc.query("SELECT logo, primary_color, sidebar_color, app_name FROM appearance WHERE id=1",
                (rs, row) -> new Appearance(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)))
                .stream().findFirst().orElse(new Appearance(null, "#c45a1c", "#1d1d1c", "AppBarPOS"));
    }

    @PostMapping
    public Appearance save(@RequestBody Appearance value) {
        String name = value.name() == null ? read().name() : value.name().strip();
        if (name.isBlank() || name.length() > 60 || name.chars().anyMatch(Character::isISOControl))
            throw CatalogException.invalid("Escribe un nombre de 1 a 60 caracteres.");
        String logo = value.logo();
        if (value.primary() == null || !value.primary().matches("#[0-9a-fA-F]{6}") ||
                value.sidebar() == null || !value.sidebar().matches("#[0-9a-fA-F]{6}") ||
                (logo != null && (logo.length() > 500000 || !logo.matches("data:image/png;base64,iVBORw0KGgo[A-Za-z0-9+/]+=*"))))
            throw CatalogException.invalid("Revisa los colores y el logo seleccionado.");
        jdbc.update("INSERT OR REPLACE INTO appearance (id, logo, primary_color, sidebar_color, app_name) VALUES (1, ?, ?, ?, ?)",
                logo, value.primary(), value.sidebar(), name);
        return new Appearance(logo, value.primary(), value.sidebar(), name);
    }
}
