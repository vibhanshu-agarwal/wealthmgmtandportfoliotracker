package com.wealth.gateway.security;


import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;

import java.util.List;

import static org.springframework.security.config.Customizer.withDefaults;

@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {

    @Value("${app.cors.allowed-origin-patterns:http://localhost:3000,http://127.0.0.1:3000}")
    private List<String> allowedOriginPatterns;

    @Bean
    SecurityWebFilterChain springSecurityFilterChain(ServerHttpSecurity http) {

        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .authorizeExchange(exchanges -> exchanges
                        // Only /actuator/health is public — the sole actuator endpoint any
                        // consumer reads. Everything else under /actuator is denied outright
                        // rather than merely authenticated: no signed-in demo user should be able
                        // to read env, beans, configprops or mappings, and loggers/refresh accept
                        // POST. This is the authoritative guard, because
                        // management.endpoints.web.exposure is env-overridable and narrowing
                        // exposure alone can be undone by configuration.
                        .pathMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .pathMatchers("/actuator/**").denyAll()
                        .pathMatchers("/api/auth/**").permitAll()
                        .pathMatchers("/api/portfolio/health").permitAll()
                        .pathMatchers("/api/market/health").permitAll()
                        .pathMatchers("/api/insights/health").permitAll()
                        // Golden-State seeder: JWT is bypassed at the gateway; each downstream
                        // service gates /api/internal/** on X-Internal-Api-Key instead.
                        .pathMatchers("/api/internal/**").permitAll()
                        .pathMatchers("/api/**").authenticated()
                        .anyExchange().authenticated()
                )
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(withDefaults()))
                .build();
    }

    /**
     * Exposed as a bean so {@code AuthRateLimitFilter} can apply the same CORS contract to the
     * responses it short-circuits. It runs ahead of Spring's CORS filter, so a throttled response
     * would otherwise carry no CORS headers and the browser would report a network error instead
     * of the 429. Sharing this bean keeps one allow-list rather than two that can drift.
     */
    @Bean
    CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOriginPatterns(allowedOriginPatterns);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        // If-None-Match: B2 Task 9.1 — without it, a cross-origin browser's own preflight
        // check refuses to send the conditional-revalidation header fetchCatalog relies on
        // (Task 1.11), degrading every "revalidate" into a full GET.
        config.setAllowedHeaders(
                List.of("Authorization", "Content-Type", "X-Requested-With", "If-None-Match"));
        // ETag: B2 Task 9.1 — without an explicit exposedHeaders entry, the browser's
        // fetch() cannot read a cross-origin response's ETag at all (the CORS-safelisted
        // response headers do not include it), so fetchCatalog's
        // `response.headers.get("ETag")` silently reads null and conditional
        // revalidation never engages — with no visible error anywhere.
        config.setExposedHeaders(List.of("ETag"));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
