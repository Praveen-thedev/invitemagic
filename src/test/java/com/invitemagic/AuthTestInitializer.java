package com.invitemagic;

import com.invitemagic.auth.AccountPrincipal;
import com.invitemagic.database.DisposableMysql;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import java.nio.file.Files;
import java.nio.file.Path;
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
        String url = DisposableMysql.sourceUrl();
        try (var connection = DisposableMysql.open(url)) {
            TestPropertyValues.of(
                    "spring.datasource.url=" + url,
                    "spring.datasource.username=" + DisposableMysql.user(),
                    "spring.datasource.password=" + DisposableMysql.password(),
                    "spring.datasource.hikari.jdbc-url=" + url,
                    "spring.datasource.hikari.username=" + DisposableMysql.user(),
                    "spring.datasource.hikari.password=" + DisposableMysql.password(),
                    "spring.flyway.enabled=false",
                    "spring.sql.init.mode=never").applyTo(context);
        } catch (Exception e) {
            throw new IllegalStateException("Disposable database identity verification failed", e);
        }
        try {
            Path root = Path.of(context.getEnvironment().getProperty("app.storage.location", ""));
            if (root.isAbsolute()) {
                Path temp = Path.of(System.getProperty("java.io.tmpdir")).toRealPath();
                Path existing = Files.exists(root) ? root : root.getParent();
                if (existing == null || !root.normalize().startsWith(temp) || root.normalize().equals(temp)
                        || !existing.toRealPath().startsWith(temp)) {
                    throw new IllegalStateException("Test storage must be under the JVM temporary directory");
                }
            } else {
                root = Files.createTempDirectory("invitemagic-test-storage-");
            }
            TestPropertyValues.of("app.storage.location=" + root, "app.security.jwt.secret=" + KEY,
                    "app.assets.root=" + root, "app.assets.legacy-root=" + root,
                    "app.assets.legacy-original-root=").applyTo(context);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Cannot allocate disposable test storage", e);
        }
    }
    public static void authenticate(Long customerId) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                new AccountPrincipal(1L, customerId), null, List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER"))));
    }
}
