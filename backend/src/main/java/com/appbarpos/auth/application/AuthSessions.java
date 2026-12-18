package com.appbarpos.auth.application;

import com.appbarpos.auth.domain.Administrator;
import com.appbarpos.auth.repository.AdministratorRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class AuthSessions {
    private final AdministratorRepository repository;
    private final SellerAccess sellers;

    public AuthSessions(AdministratorRepository repository, SellerAccess sellers) { this.repository = repository; this.sellers = sellers; }

    public void establishSeller(HttpServletRequest request, SellerAccess.Seller seller) {
        HttpSession previous = request.getSession(false);
        if (previous != null) previous.invalidate();
        HttpSession session = request.getSession(true);
        session.setAttribute("sellerId", seller.id());
        session.setAttribute("sellerVersion", seller.version());
    }
    public boolean isSeller(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        return session != null && session.getAttribute("sellerVersion") != null;
    }
    public Optional<SellerAccess.Seller> currentSeller(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (!isSeller(request)) return Optional.empty();
        Object id = session.getAttribute("sellerId");
        var seller = id instanceof Long ? sellers.byId((Long) id) : Optional.<SellerAccess.Seller>empty();
        if (seller.isPresent() && seller.get().active() && Integer.valueOf(seller.get().version()).equals(session.getAttribute("sellerVersion"))) return seller;
        session.invalidate();
        return Optional.empty();
    }

    public void establish(HttpServletRequest request, Administrator admin) {
        HttpSession previous = request.getSession(false);
        if (previous != null) previous.invalidate();
        HttpSession session = request.getSession(true);
        session.setAttribute("administratorId", admin.id());
        session.setAttribute("credentialVersion", admin.credentialVersion());
    }

    public Optional<Administrator> current(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null) return Optional.empty();
        if (isSeller(request)) return currentSeller(request).isPresent() ? repository.find() : Optional.empty();
        Optional<Administrator> admin = repository.find();
        if (admin.isPresent() && Long.valueOf(admin.get().id()).equals(session.getAttribute("administratorId")) &&
                Integer.valueOf(admin.get().credentialVersion()).equals(session.getAttribute("credentialVersion"))) {
            return admin;
        }
        session.invalidate();
        return Optional.empty();
    }

    public Administrator require(HttpServletRequest request) {
        return current(request).orElseThrow(AuthService::unauthenticated);
    }
    public String username(HttpServletRequest request) {
        return currentSeller(request).map(SellerAccess.Seller::username).orElseGet(() -> require(request).username());
    }

    public void invalidate(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) session.invalidate();
    }

    public boolean configured() { return repository.find().isPresent(); }
}
