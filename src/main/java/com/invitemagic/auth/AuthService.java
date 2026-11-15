package com.invitemagic.auth;

import com.invitemagic.auth.dto.*;
import com.invitemagic.customer.Customer;
import com.invitemagic.customer.CustomerRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class AuthService {
    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private final UserAccountRepository users;
    private final CustomerRepository customers;
    private final PasswordEncoder passwords;
    private final JwtEncoder encoder;
    private final JwtProperties jwt;
    private final String dummyHash;

    public AuthService(UserAccountRepository users, CustomerRepository customers,
                       PasswordEncoder passwords, JwtEncoder encoder, JwtProperties jwt) {
        this.users = users;
        this.customers = customers;
        this.passwords = passwords;
        this.encoder = encoder;
        this.jwt = jwt;
        this.dummyHash = passwords.encode(UUID.randomUUID().toString());
    }

    @Transactional
    public ProfileResponse register(RegisterRequest request) {
        String login = normalize(request.login());
        // Never link a pre-existing customer by an unverified phone number.
        String phone = normalizePhone(request.phoneNumber());
        if (users.existsByLoginIdentifier(login) || customers.findByPhoneNumber(phone).isPresent()
                || customers.findByPhoneNumber("+" + phone).isPresent()) {
            log.warn("event=registration_rejected");
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Unable to complete request with these details");
        }
        Customer customer = new Customer(phone);
        customer.setCustomerName(request.displayName());
        customer = customers.saveAndFlush(customer);
        UserAccount account = users.saveAndFlush(new UserAccount(login, passwords.encode(request.password()), customer));
        log.info("event=registration_success userId={}", account.getId());
        return new ProfileResponse(account.getId(), request.displayName(), account.getRole().name());
    }

    public TokenResponse login(LoginRequest request) {
        UserAccount user = users.findByLoginIdentifier(normalize(request.login())).orElse(null);
        boolean matches = passwords.matches(request.password(), user == null ? dummyHash : user.getPasswordHash());
        if (user == null || !matches || !user.isEnabled() || user.isLocked()) {
            log.warn("event=authentication_failed");
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials");
        }
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer(jwt.issuer())
                .subject(user.getId().toString()).audience(List.of(jwt.audience()))
                .issuedAt(now).expiresAt(now.plusSeconds(jwt.ttlSeconds())).id(UUID.randomUUID().toString()).build();
        String token = encoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
        log.info("event=authentication_success userId={}", user.getId());
        return new TokenResponse(token, "Bearer", jwt.ttlSeconds());
    }

    public static String normalize(String login) { return login.trim().toLowerCase(Locale.ROOT); }
    private static String normalizePhone(String phone) { return phone.startsWith("+") ? phone.substring(1) : phone; }
}
