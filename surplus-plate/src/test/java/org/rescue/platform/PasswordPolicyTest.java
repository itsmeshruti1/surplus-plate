package org.rescue.platform;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class PasswordPolicyTest {
    @Test void enforcesBcryptByteLimitAndMinimumLength() {
        assertThatIllegalArgumentException().isThrownBy(() -> AccountService.validatePassword("short"));
        assertThatIllegalArgumentException().isThrownBy(() -> AccountService.validatePassword("\u20ac".repeat(25)));
        assertThatCode(() -> AccountService.validatePassword("\u20ac".repeat(24))).doesNotThrowAnyException();
    }
}
