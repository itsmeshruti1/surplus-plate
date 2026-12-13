package org.rescue.platform;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {
    @Bean static PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(12); }
    @Bean SecurityFilterChain security(HttpSecurity http, org.springframework.jdbc.core.JdbcTemplate db) throws Exception {
        return http.authorizeHttpRequests(a -> a
                .requestMatchers("/desktop/session", "/", "/css/**", "/fonts/**", "/js/**", "/login", "/register", "/ngo/register", "/volunteer/register", "/error", "/forgot-password", "/reset-password", "/actuator/health", "/favicon.ico").permitAll()
                .requestMatchers("/ngo/dashboard").hasRole("NGO")
                .requestMatchers("/volunteer/dashboard").hasRole("VOLUNTEER")
                .requestMatchers("/admin/**").hasRole("ADMIN")
                .requestMatchers("/donations/**").hasRole("DONOR")
                .requestMatchers("/claim/**").hasRole("NGO")
                .anyRequest().authenticated())
            .addFilterBefore(new AuthGuard(db), org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter.class)
            .formLogin(f -> f.loginPage("/login").defaultSuccessUrl("/dashboard", true).permitAll())
            .logout(l -> l.logoutSuccessUrl("/login?logout"))
            .build();
    }
}
