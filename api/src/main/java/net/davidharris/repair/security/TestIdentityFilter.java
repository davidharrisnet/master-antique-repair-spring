package net.davidharris.repair.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * TEMPORARY, TEST ONLY. Stands in for the Cognito/BFF session until the security stage:
 * X-Test-User-Id and X-Test-Role (CUSTOMER, EMPLOYEE, MANAGER) become the signed-in user.
 * Only registered under the "test-identity" profile; it must never run in a deployed app,
 * because anyone can send these headers. Remove when the OIDC session replaces it.
 */
public class TestIdentityFilter extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String id = req.getHeader("X-Test-User-Id");
        String role = req.getHeader("X-Test-Role");
        if (id != null && role != null) {
            try {
                var auth = UsernamePasswordAuthenticationToken.authenticated(
                    Integer.valueOf(id), null, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
                SecurityContextHolder.getContext().setAuthentication(auth);
            } catch (NumberFormatException ignored) {
                // an unparsable id stays anonymous
            }
        }
        chain.doFilter(req, res);
    }
}
