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
        var env=context.getEnvironment();
        String url=env.getProperty("spring.datasource.url","");
        if(!url.matches("jdbc:mysql://127\\.0\\.0\\.1:13307/invite_task[345]_[a-z0-9_]+(?:\\?.*)?"))
            throw new IllegalStateException("Backend integration tests require an explicitly configured disposable datasource");
        try(var connection=java.sql.DriverManager.getConnection(url,env.getProperty("spring.datasource.username"),env.getProperty("spring.datasource.password"))){
            com.invitemagic.database.DisposableMysql.verify(connection);
        }catch(Exception e){throw new IllegalStateException("Disposable database identity verification failed",e);}
        try{
            String root=context.getEnvironment().getProperty("app.storage.location");
            if(root==null||!java.nio.file.Path.of(root).isAbsolute())
                TestPropertyValues.of("app.storage.location="+java.nio.file.Files.createTempDirectory("invitemagic-test-storage-")).applyTo(context);
            TestPropertyValues.of("app.security.jwt.secret="+KEY,
                    "app.assets.root=${app.storage.location}","app.assets.legacy-root=${app.storage.location}","app.assets.legacy-original-root=").applyTo(context);
        }catch(java.io.IOException e){throw new IllegalStateException("Cannot allocate disposable test storage",e);}
    }
    public static void authenticate(Long customerId) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                new AccountPrincipal(1L, customerId), null, List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER"))));
    }
}
