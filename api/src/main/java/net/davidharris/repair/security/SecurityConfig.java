package net.davidharris.repair.security;

import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;

/**
 * Deny by default; the role-by-permission matrix as URL rules; JSON-style 401 (no redirect) and 403.
 * Legacy redirected a wrong-role user to the login page; an API answers 401 (not signed in) or 403
 * (wrong role). Ownership rules (404 for others' records) are enforced in the controllers.
 * The identity source is the temporary TestIdentityFilter until the Cognito/BFF stage.
 * CSRF is off while identity is header based; it returns with the cookie session.
 */
@Configuration
public class SecurityConfig {
    @Bean
    @Profile("test-identity")
    SecurityFilterChain api(HttpSecurity http) throws Exception {
        http
            .csrf(AbstractHttpConfigurer::disable)
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .addFilterBefore(new TestIdentityFilter(), AnonymousAuthenticationFilter.class)
            .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
            .authorizeHttpRequests(a -> a
                // A 403, 400 or 500 is sent with sendError, which a real server forwards to /error as an
                // ERROR dispatch; the identity filter does not run on it, so denying it turned every such
                // status into 401 (found by the live end-to-end run; MockMvc never dispatches to /error).
                // Only the ERROR dispatch is permitted: a request for /error itself is still denied.
                .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                .requestMatchers(HttpMethod.GET, "/api/tickets/mine").hasRole("CUSTOMER")
                .requestMatchers(HttpMethod.POST, "/api/tickets").hasRole("CUSTOMER")
                .requestMatchers(HttpMethod.GET, "/api/tickets/unassigned", "/api/tickets/assigned-to-me").hasRole("EMPLOYEE")
                .requestMatchers(HttpMethod.POST, "/api/tickets/*/take", "/api/tickets/*/complete").hasRole("EMPLOYEE")
                .requestMatchers(HttpMethod.POST, "/api/tickets/*/comments").hasAnyRole("CUSTOMER", "EMPLOYEE")
                .requestMatchers("/api/tickets/**", "/api/employees/**", "/api/customers/**",
                    "/api/comments/**", "/api/audit-log/**", "/api/metrics/**").hasRole("MANAGER")
                .anyRequest().denyAll());
        return http.build();
    }
}
