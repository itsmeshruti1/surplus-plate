package org.rescue.platform;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

final class AuthGuard extends OncePerRequestFilter {
    private record Bucket(long until, int count) {
    }

    private final Map<String, Bucket> buckets = new LinkedHashMap<>();
    private final JdbcTemplate db;

    AuthGuard(JdbcTemplate db) {
        this.db = db;
    }

    private synchronized boolean allow(String key, int limit) {
        long now = Instant.now().getEpochSecond();
        Bucket bucket = buckets.get(key);
        if (bucket == null || bucket.until <= now) {
            if (buckets.size() >= 20000) {
                buckets.values().removeIf(b -> b.until <= now);
                if (buckets.size() >= 20000)
                    return false;
            }
            buckets.put(key, new Bucket(now + 900, 1));
            return true;
        }
        if (bucket.count >= limit)
            return false;
        buckets.put(key, new Bucket(bucket.until, bucket.count + 1));
        return true;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof LoginUser user &&
                !Boolean.TRUE.equals(
                        db.queryForObject("SELECT COUNT(*)=1 FROM accounts WHERE email=? AND password_version=?",
                                Boolean.class, user.getUsername(), user.version))) {
            if (req.getSession(false) != null)
                req.getSession(false).invalidate();
            SecurityContextHolder.clearContext();
            res.sendRedirect(req.getContextPath() + "/login");
            return;
        }
        String path = req.getServletPath();
        if (path.isEmpty())
            path = req.getRequestURI().substring(req.getContextPath().length());
        if ("POST".equals(req.getMethod())
                && java.util.Set.of("/login", "/forgot-password", "/reset-password").contains(path)
                && !allow(path + ":" + req.getRemoteAddr(), path.equals("/login") ? 20 : 10)) {
            res.setHeader("Retry-After", "900");
            res.sendError(429, "Too many attempts. Try again in 15 minutes.");
            return;
        }
        chain.doFilter(req, res);
    }
}
