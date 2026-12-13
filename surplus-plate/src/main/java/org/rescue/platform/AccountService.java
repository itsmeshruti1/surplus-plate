package org.rescue.platform;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService implements UserDetailsService {
    public record Account(long id, String email, String name, String role, String phone,
                          String address, String credential, String status, String rejectionReason) {
        public String statusLabel() { return verified() ? "Approved" : status.equals("PENDING") ? "Pending" : "Rejected"; }
        public boolean is(String expected) { return role.equals(expected); }
        public boolean verified() { return status.equals("VERIFIED"); }
    }
    private final JdbcTemplate db;
    private final PasswordEncoder encoder;
    public AccountService(JdbcTemplate db, PasswordEncoder encoder) { this.db = db; this.encoder = encoder; }
    static Account map(ResultSet r, int row) throws SQLException {
        return new Account(r.getLong("id"), r.getString("email"), r.getString("name"), r.getString("role"),
                r.getString("phone"), r.getString("address"), r.getString("credential"), r.getString("status"),r.getString("rejection_reason"));
    }
    public Account current() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth.getName().equals("anonymousUser"))
            throw new AccessDeniedException("Please sign in.");
        return byEmail(auth.getName());
    }
    public Account byEmail(String email) {
        return db.query("SELECT * FROM accounts WHERE email=?", AccountService::map, normalize(email))
                .stream().findFirst().orElseThrow(() -> new UsernameNotFoundException("Account not found"));
    }
    public Account byId(long id) {
        return db.query("SELECT * FROM accounts WHERE id=?", AccountService::map, id)
                .stream().findFirst().orElseThrow(() -> new IllegalArgumentException("Account not found."));
    }
    public List<Account> reviewQueue() { return db.query("SELECT * FROM accounts WHERE role IN ('DONOR','NGO') ORDER BY created_at DESC", AccountService::map); }
    public void require(Account a, String role) { if (!a.is(role)) throw new AccessDeniedException("This action requires the " + role + " role."); }
    public void requireVerified(Account a) { if (!a.verified()) throw new AccessDeniedException("Your account must be approved first."); }
    static boolean validEmail(String email) { return email != null && email.length() <= 254 && !hasControlCharacters(email) && email.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+"); }
    static String normalize(String s) { return s.trim().toLowerCase(Locale.ROOT); }
    @Override public UserDetails loadUserByUsername(String email) {
        Account a = byEmail(email);
        return db.queryForObject("SELECT password_hash,password_version FROM accounts WHERE id=?", (row, n) ->
            new LoginUser(a.email(), row.getString(1), a.role(), row.getLong(2)), a.id());
    }
    @Transactional
    public Account register(String email, String password, String name, String role, String phone, String address, String credential) {
        if (!List.of("DONOR", "NGO", "VOLUNTEER").contains(role)) throw new IllegalArgumentException("Choose a valid account type.");
        return create(email, password, name, role, phone, address, credential, role.equals("VOLUNTEER") ? "VERIFIED" : "PENDING");
    }
    Account create(String email, String password, String name, String role, String phone, String address, String credential, String status) {
        if (email != null) email = normalize(email);
        validatePassword(password);
        if (!validEmail(email))
            throw new IllegalArgumentException("Enter a valid email address.");
        check(name, 120, "Name"); check(phone, 30, "Phone"); check(address, 500, "Address");
        if (!role.equals("VOLUNTEER")) check(credential, 300, "Registration or food-business credential");
        if (credential != null && credential.length() > 300) throw new IllegalArgumentException("Credential must be at most 300 characters.");
        if (credential != null && hasControlCharacters(credential)) throw new IllegalArgumentException("Enter a valid credential.");
        if (db.queryForObject("SELECT COUNT(*) FROM accounts WHERE email=?", Long.class, normalize(email)) > 0)
            throw new org.springframework.dao.DuplicateKeyException("Account already exists");
        db.update("INSERT INTO accounts(email,password_hash,name,role,phone,address,credential,status) VALUES (?,?,?,?,?,?,?,?)",
                normalize(email), encoder.encode(password), name.trim(), role, phone.trim(), address.trim(), credential == null ? "" : credential.trim(), status);
        return byEmail(email);
    }
    static void validatePassword(String password) {
        if (password == null || password.length() < 12 || password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72)
            throw new IllegalArgumentException("Use a password of at least 12 characters and at most 72 UTF-8 bytes.");
    }
    static boolean hasControlCharacters(String value) {
        return value.chars().anyMatch(c -> Character.isISOControl(c) && c != 10 && c != 13 && c != 9);
    }
    public static void check(String s, int max, String field) {
        if (s != null && hasControlCharacters(s)) throw new IllegalArgumentException("Enter a valid " + field.toLowerCase(Locale.ROOT) + ".");
        if (s == null || s.isBlank() || s.length() > max) throw new IllegalArgumentException(field + " is required (maximum " + max + " characters).");
    }
    @Transactional
    public void review(long id, String status, String reason) {
        Account admin = current(); require(admin, "ADMIN");
        if (!List.of("VERIFIED", "REJECTED").contains(status)) throw new IllegalArgumentException("Invalid review decision.");
        Account subject = byId(id);
        if (!List.of("NGO", "DONOR").contains(subject.role())) throw new IllegalArgumentException("Only donor and NGO credentials can be reviewed.");
        if (hasControlCharacters(reason)) throw new IllegalArgumentException("Enter a valid rejection reason.");
        if (reason.length() > 500) throw new IllegalArgumentException("Limit the rejection reason to 500 characters.");
        if (db.update("UPDATE accounts SET status=?, rejection_reason=? WHERE id=? AND status='PENDING'",
                status, status.equals("REJECTED") ? reason.strip() : null, id) != 1)
            throw new ReviewConflict();
        db.update("INSERT INTO audit_events(actor_id,action,details) VALUES (?,'ACCOUNT_REVIEW',?)", admin.id(), "Account " + id + ": " + status);
        db.update("INSERT INTO notifications(account_id,type,message,event_key) VALUES (?,'ACCOUNT_REVIEW',?,?)", id, "Your account review result: " + status, java.util.UUID.randomUUID().toString());
    }
}
