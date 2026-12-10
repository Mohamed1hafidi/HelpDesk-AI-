package com.helpdesk.core.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.helpdesk.core.domain.entity.User;
import com.helpdesk.core.domain.enums.Role;
import java.lang.reflect.Field;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class JwtServiceTest {

    private final JwtService jwtService = new JwtService(
        "test-only-jwt-signing-secret-for-unit-tests-0123456789",
        900_000L
    );

    @Test
    void generatesAndValidatesAccessToken() throws Exception {
        User user = new User("employee@helpdesk.local", "hashed", "Employee One", Role.EMPLOYEE);
        Field idField = User.class.getDeclaredField("id");
        idField.setAccessible(true);
        idField.set(user, UUID.randomUUID());

        String token = jwtService.generateAccessToken(new UserPrincipal(user));
        assertTrue(jwtService.isTokenValid(token));
        assertEquals("employee@helpdesk.local", jwtService.extractEmail(token));
    }

    @Test
    void rejectsMalformedOrTamperedToken() {
        assertFalse(jwtService.isTokenValid("not.a.valid.jwt"));
    }
}
