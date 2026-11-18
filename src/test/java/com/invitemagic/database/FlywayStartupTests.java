package com.invitemagic.database;

import com.invitemagic.AuthTestInitializer;
import com.invitemagic.InvitemagicApplication;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class FlywayStartupTests {
    @TempDir Path root;
    @Test void optInBootMigratesEmptyDatabaseBeforeHibernateValidation()throws Exception{
        String url=DisposableMysql.create("boot");
        try(var context=org.springframework.boot.SpringApplication.run(InvitemagicApplication.class,
                "--spring.datasource.url="+url,"--spring.datasource.username="+DisposableMysql.user(),
                "--spring.datasource.password="+DisposableMysql.password(),"--spring.flyway.enabled=true",
                "--spring.datasource.hikari.jdbc-url="+url,"--spring.sql.init.mode=never",
                "--spring.flyway.url="+url,"--spring.flyway.user="+DisposableMysql.user(),"--spring.flyway.password="+DisposableMysql.password(),
                "--server.address=127.0.0.1","--server.port=0","--app.security.jwt.secret="+AuthTestInitializer.KEY,
                "--app.storage.location="+root,"--app.assets.root="+root,"--app.assets.legacy-root="+root)){
            Flyway flyway=context.getBean(Flyway.class);flyway.validate();assertEquals(0,flyway.migrate().migrationsExecuted);
            assertNotNull(context.getBean(jakarta.persistence.EntityManagerFactory.class));
            assertFalse(flyway.getConfiguration().isBaselineOnMigrate());assertTrue(flyway.getConfiguration().isCleanDisabled());
            assertEquals(0,flyway.getConfiguration().getIgnoreMigrationPatterns().length,"Missing latest migrations must not be silently ignored by Boot");
        }
    }
}
