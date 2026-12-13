package com.invitemagic.auth;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.time.Duration;
import java.util.Base64;
import java.util.List;

@Configuration
@EnableConfigurationProperties(JwtProperties.class)
public class SecurityConfiguration {
    private static final Logger log = LoggerFactory.getLogger(SecurityConfiguration.class);

    @Bean
    SecretKey signingKey(JwtProperties properties) {
        byte[] bytes;
        try { bytes = Base64.getDecoder().decode(properties.secret()); }
        catch (IllegalArgumentException e) { throw new IllegalStateException("JWT secret must be base64 encoded"); }
        if (bytes.length < 32) throw new IllegalStateException("JWT secret must contain at least 32 random bytes");
        return new SecretKeySpec(bytes, "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKey signingKey) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(signingKey));
    }

    @Bean
    JwtDecoder jwtDecoder(SecretKey signingKey, JwtProperties properties) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(signingKey).macAlgorithm(MacAlgorithm.HS256).build();
        OAuth2TokenValidator<Jwt> requiredClaims = jwt -> {
            boolean valid = jwt.getAudience() != null && jwt.getAudience().contains(properties.audience())
                    && jwt.getExpiresAt() != null && jwt.getIssuedAt() != null
                    && jwt.getSubject() != null && jwt.getSubject().matches("[1-9][0-9]{0,18}")
                    && !jwt.getIssuedAt().isAfter(java.time.Instant.now().plusSeconds(30))
                    && jwt.getExpiresAt().isAfter(jwt.getIssuedAt())
                    && Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt()).getSeconds() <= properties.ttlSeconds();
            return valid ? OAuth2TokenValidatorResult.success() : OAuth2TokenValidatorResult.failure(
                    new OAuth2Error("invalid_token", "Invalid access token", null));
        };
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(Duration.ZERO), new JwtIssuerValidator(properties.issuer()), requiredClaims));
        return decoder;
    }

    @Bean
    PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(12); }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, UserAccountRepository users, JwtDecoder decoder, ClientAddress addresses,
            @Value("${management.server.port:-1}") int managementPort) throws Exception {
        http.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // Credentials are exclusively explicit Authorization headers, never cookies or sessions.
                .csrf(csrf -> csrf.disable())
                .headers(headers -> headers
                        .httpStrictTransportSecurity(hsts -> hsts.disable())
                        .addHeaderWriter(new DocumentSecurityHeaders()))
                .cors(Customizer.withDefaults())
                .requestCache(cache -> cache.disable())
                .formLogin(form -> form.disable()).httpBasic(basic -> basic.disable()).logout(logout -> logout.disable())
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(request -> request.getLocalPort() == managementPort
                                && "127.0.0.1".equals(request.getRemoteAddr())
                                && HttpMethod.GET.matches(request.getMethod())
                                && ("/actuator/health/liveness".equals(request.getRequestURI())
                                || "/actuator/health/readiness".equals(request.getRequestURI())
                                || "/actuator/health/video".equals(request.getRequestURI()))).permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/register", "/api/v1/auth/login").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/webhooks/razorpay").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/public/shares/*/rsvps").permitAll()
                        .requestMatchers(HttpMethod.GET,"/api/v1/public/guests/*/invitation","/api/v1/public/guests/*/image","/api/v1/public/guests/*/pdf").permitAll()
                        .requestMatchers(HttpMethod.POST,"/api/v1/public/guests/*/rsvp").permitAll()
                        .requestMatchers(HttpMethod.GET, "/", "/index.html", "/app.css", "/app.js").permitAll()
                        .requestMatchers(HttpMethod.GET,"/templates","/templates/*","/register","/login","/dashboard","/account",
                                "/invitations","/invitations/new","/invitations/*","/invitations/*/edit",
                                "/invitations/*/guests","/invitations/*/rsvps","/invitations/*/cinematic",
                                "/invitations/new/studio","/invitations/studio/*/*","/i/*","/g/*","/invitations/*/website","/w/*",
                                "/checkout/*","/orders").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/public/weddings/*", "/api/v1/public/weddings/*/guest", "/api/v1/public/weddings/*/assets/*",
                                "/api/v1/public/wedding-fonts/v1/lora.ttf", "/api/v1/public/wedding-fonts/v1/devanagari.ttf").permitAll()
                        .requestMatchers(HttpMethod.HEAD, "/api/v1/public/weddings/*/assets/*").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/public/invitations/*", "/api/v1/public/invitations/*/image", "/api/v1/public/invitations/*/pdf").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/templates", "/api/v1/templates/*/preview").permitAll()
                        .requestMatchers(HttpMethod.GET,"/api/v1/packages").permitAll()
                        .requestMatchers("/api/v1/invitations", "/api/v1/invitations/**", "/api/v1/studio/drafts", "/api/v1/studio/drafts/**", "/api/v1/cinematic/templates",
                                "/api/v1/cinematic/music",
                                "/api/v1/me", "/api/v1/me/**","/api/v1/orders","/api/v1/orders/**")
                        .hasRole("CUSTOMER")
                        .anyRequest().denyAll())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, exception) -> {
                            log.warn("event=authentication_required method={}", request.getMethod());
                            SecurityResponses.write(request, response, 401, "Authentication required");
                        })
                        .accessDeniedHandler((request, response, exception) -> {
                            log.warn("event=access_denied method={}", request.getMethod());
                            SecurityResponses.write(request, response, 403, "Access denied");
                        }))
                .oauth2ResourceServer(resource -> resource
                        .authenticationEntryPoint((request, response, exception) -> {
                            log.warn("event=invalid_bearer_token");
                            SecurityResponses.write(request, response, 401, "Invalid access token");
                        })
                        .jwt(jwt -> jwt.decoder(decoder).jwtAuthenticationConverter(token -> {
                            UserAccount account;
                            try { account = users.findById(Long.valueOf(token.getSubject())).orElse(null); }
                            catch (NumberFormatException e) { throw new InvalidBearerTokenException("Invalid access token"); }
                            if (account == null || !account.isEnabled() || account.isLocked()) {
                                throw new InvalidBearerTokenException("Invalid access token");
                            }
                            // Roles and ownership come from current DB state, never client-supplied claims.
                            return UsernamePasswordAuthenticationToken.authenticated(
                                    new AccountPrincipal(account.getId(), account.getCustomer().getId()), null,
                                    List.of(new SimpleGrantedAuthority("ROLE_" + account.getRole().name())));
                        })))
                .addFilterBefore(new AuthRequestFilter(addresses), BearerTokenAuthenticationFilter.class);
        return http.build();
    }
}

