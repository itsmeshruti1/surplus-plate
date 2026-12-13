package org.rescue.platform;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class AdminBootstrap implements ApplicationRunner {
    private final AccountService accounts;
    private final JdbcTemplate db;
    private final String email, password;
    public AdminBootstrap(AccountService accounts, JdbcTemplate db, @Value("${app.admin.email}") String email,
                          @Value("${app.admin.password}") String password) {
        this.accounts = accounts; this.db = db; this.email = email; this.password = password;
    }
    @Override @Transactional public void run(ApplicationArguments args) {
        if (email.isBlank() && password.isBlank()) return;
        if (email.isBlank() || password.isBlank()) throw new IllegalArgumentException("Set both ADMIN_EMAIL and ADMIN_PASSWORD.");
        var existing = db.query("SELECT role FROM accounts WHERE email=?", (r, n) -> r.getString(1), AccountService.normalize(email));
        if (!existing.isEmpty()) {
            if (!existing.getFirst().equals("ADMIN")) throw new IllegalStateException("Bootstrap email belongs to a non-admin account.");
            return;
        }
        accounts.create(email, password, "Administrator", "ADMIN", "Not provided", "Administration", "Bootstrap administrator", "VERIFIED");
    }
}
