package org.rescue.platform;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@EnableAsync
public class PasswordRecovery {
    @org.springframework.context.annotation.Bean
    static HttpClient mailClient() { return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build(); }

    private final JdbcTemplate db;
    private final PasswordEncoder encoder;
    private final ObjectMapper json;
    private final Environment env;
    private final String base, key, from;
    private final SecureRandom random = new SecureRandom();
    private final HttpClient client;
    private static final org.slf4j.Logger log = LoggerFactory.getLogger(PasswordRecovery.class);

    PasswordRecovery(JdbcTemplate db, PasswordEncoder encoder, ObjectMapper json, Environment env, HttpClient client,
            @Value("${app.public-url}") String base, @Value("${app.mail-key}") String key,
            @Value("${app.mail-from}") String from) {
        this.client=client; this.db=db; this.encoder=encoder; this.json=json; this.env=env;
        this.base=base; this.key=key; this.from=from;
        if (env.acceptsProfiles(Profiles.of("prod")) &&
                (!base.startsWith("https://") || key.isBlank() || from.isBlank()))
            throw new IllegalStateException("Configure HTTPS PUBLIC_URL, RESEND_API_KEY and MAIL_FROM for production.");
    }
    static String digest(String token) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII))); }
        catch (NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }
    @Async
    public void request(String email) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        if (db.update("UPDATE accounts SET reset_hash=?, reset_expires=? WHERE email=?", digest(token),
                Timestamp.from(Instant.now().plusSeconds(1200)), email) == 0) return;
        String link = base + "/reset-password?token=" + token;
        if (key.isBlank() && env.acceptsProfiles(Profiles.of("dev & !prod"))) {
            log.info("Development password reset link: {}", link);
            return;
        }
        try {
            if (key.isBlank() || from.isBlank()) throw new IllegalStateException();
            String body = json.writeValueAsString(Map.of("from",from,"to",List.of(email),"subject","Reset your Surplus Plate password",
                    "text","Use this link within 20 minutes to choose a new password: " + link));
            var message = HttpRequest.newBuilder(URI.create("https://api.resend.com/emails"))
                    .timeout(Duration.ofSeconds(10)).header("Authorization","Bearer " + key)
                    .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build();
            if (client.send(message,HttpResponse.BodyHandlers.discarding()).statusCode()/100 != 2)
                throw new IllegalStateException();
        } catch (Exception ex) {
            if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
            db.update("UPDATE accounts SET reset_hash=NULL, reset_expires=NULL WHERE reset_hash=?", digest(token));
            log.error("Password reset email delivery failed. Check mail provider configuration and availability.");
        }
    }
    @Transactional
    public void reset(String token, String password, String confirmation) {
        AccountService.validatePassword(password);
        if (!password.equals(confirmation)) throw new IllegalArgumentException("Passwords must match.");
        String invalid = "This reset link is invalid or has expired. Request a new link.";
        if (!token.matches("[A-Za-z0-9_-]{43}")) throw new IllegalArgumentException(invalid);
        int changed = db.update("UPDATE accounts SET password_hash=?, password_version=password_version+1, reset_hash=NULL, reset_expires=NULL WHERE reset_hash=? AND reset_expires>CURRENT_TIMESTAMP",
                encoder.encode(password), digest(token));
        if (changed != 1) throw new IllegalArgumentException(invalid);
    }
}
