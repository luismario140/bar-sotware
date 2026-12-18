package com.appbarpos.auth.api;

import com.appbarpos.auth.application.AuthService;
import com.appbarpos.auth.application.AuthSessions;
import com.appbarpos.auth.application.RecoveryService;
import com.appbarpos.auth.application.SellerAccess;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService service;
    private final AuthSessions sessions;
    private final RecoveryService recovery;
    private final SellerAccess sellers;

    public AuthController(AuthService service, AuthSessions sessions, RecoveryService recovery, SellerAccess sellers) {
        this.service = service;
        this.sessions = sessions;
        this.recovery = recovery;
        this.sellers = sellers;
    }

    @GetMapping("/session")
    public AuthState state(HttpServletRequest request) {
        var seller = sessions.currentSeller(request);
        if (seller.isPresent()) return new AuthState(true, true, seller.get().username(), null, "SELLER");
        var admin = sessions.current(request);
        return new AuthState(sessions.configured(), admin.isPresent(), admin.map(value -> value.username()).orElse(null), admin.map(value -> value.recoveryEmail()).orElse(null), admin.isPresent() ? "ADMIN" : null);
    }

    @PostMapping("/setup")
    public ResponseEntity<AuthState> setup(@RequestBody Credentials input, HttpServletRequest request) {
        var admin = service.setup(input.username(), input.pin(), input.recoveryEmail());
        sessions.establish(request, admin);
        return ResponseEntity.status(201).body(new AuthState(true, true, admin.username(), admin.recoveryEmail(), "ADMIN"));
    }

    @PostMapping("/login")
    public AuthState login(@RequestBody Credentials input, HttpServletRequest request) {
        var seller = sellers.login(input.username(), input.pin());
        if (seller.isPresent()) {
            sessions.establishSeller(request, seller.get());
            return new AuthState(true, true, seller.get().username(), null, "SELLER");
        }
        var admin = service.login(input.username(), input.pin());
        sessions.establish(request, admin);
        return new AuthState(true, true, admin.username(), admin.recoveryEmail(), "ADMIN");
    }

    @PostMapping("/seller")
    public ResponseEntity<Void> configureSeller(@RequestBody Credentials input, HttpServletRequest request) {
        var admin = sessions.require(request);
        sellers.configure(input.username(), input.pin(), admin.username());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/sellers")
    public java.util.List<SellerAccess.SellerInfo> listSellers(HttpServletRequest request) {
        sessions.require(request);
        return sellers.list();
    }

    @PostMapping("/seller-delete")
    public ResponseEntity<Void> deleteSeller(@RequestBody SellerName input, HttpServletRequest request) {
        sessions.require(request);
        sellers.delete(input.username());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/seller-disable")
    public ResponseEntity<Void> disableSeller(@RequestBody SellerName input, HttpServletRequest request) {
        sessions.require(request);
        sellers.disable(input.username());
        return ResponseEntity.noContent().build();
    }
    public record SellerName(String username) { }
    @PostMapping("/seller-enable")
    public ResponseEntity<Void> enableSeller(@RequestBody SellerName input, HttpServletRequest request) {
        sessions.require(request);
        sellers.enable(input.username());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        if (sessions.current(request).isPresent()) service.logout();
        sessions.invalidate(request);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/credentials")
    public ResponseEntity<Void> change(@RequestBody CredentialChange input, HttpServletRequest request) {
        var admin = sessions.require(request);
        if (sellers.byName(input.username()).isPresent()) {
            throw new com.appbarpos.auth.application.AuthException(org.springframework.http.HttpStatus.BAD_REQUEST, "INVALID_INPUT", "El usuario ya está asignado al vendedor.");
        }
        service.change(admin.credentialVersion(), input.currentPin(), input.username(), input.pin(), input.recoveryEmail());
        sessions.invalidate(request);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/recovery-request")
    public ResponseEntity<Void> requestRecovery(@RequestBody RecoveryRequest input) {
        recovery.request(input.email());
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/recovery-reset")
    public ResponseEntity<Void> resetRecovery(@RequestBody RecoveryReset input, HttpServletRequest request) {
        recovery.reset(input.email(), input.code(), input.pin());
        sessions.invalidate(request);
        return ResponseEntity.noContent().build();
    }

    public record AuthState(boolean configured, boolean authenticated, String username, String recoveryEmail, String role) { }
    public record Credentials(String username, String pin, String recoveryEmail) {
        @Override public String toString() { return "Credentials[REDACTED]"; }
    }
    public record CredentialChange(String currentPin, String username, String pin, String recoveryEmail) {
        @Override public String toString() { return "CredentialChange[REDACTED]"; }
    }
    public record RecoveryRequest(String email) {
        @Override public String toString() { return "RecoveryRequest[REDACTED]"; }
    }
    public record RecoveryReset(String email, String code, String pin) {
        @Override public String toString() { return "RecoveryReset[REDACTED]"; }
    }
}
