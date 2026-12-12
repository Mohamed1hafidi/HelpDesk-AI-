package com.helpdesk.core.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Authenticates internal service-to-service requests targeting /internal/ai/**
 * using a constant-time token comparison.
 */
@Component
public class InternalServiceAuthFilter extends OncePerRequestFilter {

    public static final String TOKEN_HEADER = "X-Internal-Service-Token";

    private final byte[] expectedTokenBytes;

    public InternalServiceAuthFilter(
        @Value("${app.internal.service-token}") String expectedToken
    ) {
        this.expectedTokenBytes = expectedToken.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/internal/");
    }

    @Override
    protected void doFilterInternal(
        HttpServletRequest request,
        HttpServletResponse response,
        FilterChain filterChain
    ) throws ServletException, IOException {
        String provided = request.getHeader(TOKEN_HEADER);
        if (provided != null
            && MessageDigest.isEqual(expectedTokenBytes, provided.getBytes(StandardCharsets.UTF_8))) {
            UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                "ai-platform-internal",
                null,
                List.of(new SimpleGrantedAuthority("ROLE_INTERNAL_AI"))
            );
            SecurityContextHolder.getContext().setAuthentication(auth);
        }
        filterChain.doFilter(request, response);
    }
}
