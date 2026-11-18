package com.invitemagic.database;

import java.nio.file.Files;
import java.nio.file.Path;
import org.flywaydb.core.Flyway;

/** Entrypoint for the disposable regression and container smoke fixtures. */
public final class BootstrapTestDatabase {
    public static void main(String[] args) throws Exception {
        if (args.length == 1 && args[0].equals("--shutdown")) {
            DisposableMysql.shutdown();
            return;
        }
        if (args.length != 1) {
            throw new IllegalArgumentException("Supply the output file for the verified fixture JDBC URL");
        }

        String url = DisposableMysql.bootstrapSchema();
        try (var connection = DisposableMysql.open(url)) {
            var flyway = Flyway.configure()
                    .dataSource(url, DisposableMysql.user(), DisposableMysql.password())
                    .locations("classpath:db/migration")
                    .baselineOnMigrate(false)
                    .cleanDisabled(true)
                    .validateOnMigrate(true)
                    .validateMigrationNaming(true)
                    .ignoreMigrationPatterns(new String[0])
                    .load();
            flyway.migrate();
            flyway.validate();
            if (flyway.migrate().migrationsExecuted != 0) {
                throw new IllegalStateException("Repeated migration must be a no-op");
            }
            try (var statement = connection.createStatement()) {
                statement.executeUpdate("INSERT INTO templates(template_code, template_name) VALUES ('ROYAL_GOLD', 'Royal Gold Wedding')");
            }
        }
        Files.writeString(Path.of(args[0]), url);
    }
}
