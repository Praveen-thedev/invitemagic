package com.invitemagic;

import com.invitemagic.auth.AccountPrincipal;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;

public class AuthTestInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    public static final String KEY;
    static {
        byte[] bytes = new byte[32]; new SecureRandom().nextBytes(bytes);
        KEY = Base64.getEncoder().encodeToString(bytes);
    }
    @Override
    public void initialize(ConfigurableApplicationContext context) {
        TestPropertyValues.of("app.security.jwt.secret=" + KEY).applyTo(context);
    }
    public static void authenticate(Long customerId) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                new AccountPrincipal(1L, customerId), null, List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER"))));
    }
}
