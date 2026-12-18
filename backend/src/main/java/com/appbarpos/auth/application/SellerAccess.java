package com.appbarpos.auth.application;

import org.springframework.context.annotation.DependsOn;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import java.time.Clock;
import java.util.Optional;

@Service
@DependsOn("flyway")
public class SellerAccess {
    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    private final Clock clock;
    public SellerAccess(JdbcTemplate jdbc, PasswordEncoder encoder, Clock clock) { this.jdbc = jdbc; this.encoder = encoder; this.clock = clock; }
    public record Seller(long id, String username, String hash, int version, int failed, long lockedUntil, boolean active) { }
    public record SellerInfo(String username, boolean active) { }
    public java.util.List<SellerInfo> list() {
        return jdbc.query("SELECT username, active FROM sellers ORDER BY username COLLATE NOCASE", (rs, n) -> new SellerInfo(rs.getString("username"), rs.getBoolean("active")));
    }
    public synchronized void disable(String username) {
        var seller = byName(username).orElseThrow(() -> new AuthException(HttpStatus.NOT_FOUND, "NOT_FOUND", "El vendedor no existe."));
        jdbc.update("UPDATE sellers SET active=0, credential_version=credential_version+1 WHERE id=? AND active=1", seller.id());
    }
    public synchronized void enable(String username) {
        var seller = byName(username).orElseThrow(() -> new AuthException(HttpStatus.NOT_FOUND, "NOT_FOUND", "El vendedor no existe."));
        jdbc.update("UPDATE sellers SET active=1, credential_version=credential_version+1, failed_attempts=0, locked_until=0 WHERE id=? AND active=0", seller.id());
    }
    public synchronized void delete(String username) {
        var seller = byName(username).orElseThrow(() -> new AuthException(HttpStatus.NOT_FOUND, "NOT_FOUND", "El vendedor no existe."));
        if (jdbc.update("DELETE FROM sellers WHERE id=? AND active=0", seller.id()) != 1)
            throw new AuthException(HttpStatus.CONFLICT, "SELLER_ACTIVE", "Deshabilita al vendedor antes de eliminarlo.");
    }
    private Optional<Seller> find(String sql, Object value) {
        return jdbc.query(sql, (rs, n) -> new Seller(rs.getLong("id"), rs.getString("username"), rs.getString("pin_hash"), rs.getInt("credential_version"), rs.getInt("failed_attempts"), rs.getLong("locked_until"), rs.getBoolean("active")), value).stream().findFirst();
    }
    public Optional<Seller> byId(long id) { return find("SELECT * FROM sellers WHERE id=?", id); }
    public Optional<Seller> byName(String username) { return username == null ? Optional.empty() : find("SELECT * FROM sellers WHERE username=? COLLATE NOCASE", username.strip()); }
    public synchronized void configure(String username, String pin, String administrator) {
        if (username == null || username.isBlank() || username.strip().length() > 60 || username.codePoints().anyMatch(Character::isISOControl) || pin == null || !pin.matches("[0-9]{4}"))
            throw new AuthException(HttpStatus.BAD_REQUEST, "INVALID_INPUT", "Introduce un usuario y un PIN de 4 dígitos.");
        if (username.strip().equalsIgnoreCase(administrator)) throw new AuthException(HttpStatus.BAD_REQUEST, "INVALID_INPUT", "El usuario del vendedor debe ser diferente al del administrador.");
        if (byName(username).isPresent()) throw new AuthException(HttpStatus.CONFLICT, "ALREADY_EXISTS", "Ya existe un vendedor con ese usuario.");
        jdbc.update("INSERT INTO sellers (username,pin_hash) VALUES (?,?)", username.strip(), encoder.encode(pin));
    }
    public synchronized Optional<Seller> login(String username, String pin) {
        var seller = byName(username);
        if (seller.isEmpty() || username == null || !seller.get().username().equalsIgnoreCase(username.strip())) return Optional.empty();
        var value = seller.get();
        if (!value.active()) throw new AuthException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Usuario o PIN incorrectos.");
        if (value.lockedUntil() > clock.millis()) throw new AuthException(HttpStatus.TOO_MANY_REQUESTS, "LOCKED", "Demasiados intentos. Espera antes de volver a intentarlo.", (value.lockedUntil()-clock.millis()+999)/1000);
        if (pin == null || !pin.matches("[0-9]{4}") || !encoder.matches(pin, value.hash())) {
            int failures = value.lockedUntil() > 0 ? 1 : value.failed() + 1;
            jdbc.update("UPDATE sellers SET failed_attempts=?, locked_until=? WHERE id=?", failures >= 5 ? 0 : failures, failures >= 5 ? clock.millis()+60000 : 0, value.id());
            throw new AuthException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Usuario o PIN incorrectos.");
        }
        jdbc.update("UPDATE sellers SET failed_attempts=0, locked_until=0 WHERE id=?", value.id());
        return byId(value.id());
    }
}
