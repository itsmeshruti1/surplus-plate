package org.rescue.platform;

import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import java.util.List;

final class LoginUser extends User {
    @java.io.Serial private static final long serialVersionUID = 1L;
    final long version;
    LoginUser(String email, String hash, String role, long version) {
        super(email, hash, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
        this.version = version;
    }
}
