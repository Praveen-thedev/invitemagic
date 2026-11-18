package com.invitemagic.database;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.UUID;

/** Fail closed before test DDL or application startup. */
public final class DisposableMysql {
    private static final String SCHEMA = "invite_task[3456]_[a-z0-9_]+";
    private static final String OPTIONS = "?serverTimezone=UTC";

    private DisposableMysql() {}

    private static String endpoint() {
        String port = System.getenv("INVITEMAGIC_TEST_MYSQL_PORT");
        int number = port == null ? 13307 : Integer.parseInt(port);
        if (number < 1024 || number > 65535 || number == 3306) {
            throw new IllegalStateException("MySQL test port must be a non-default high port");
        }
        return "jdbc:mysql://127.0.0.1:" + number + "/";
    }

    public static String user() {
        return System.getProperty("spring.datasource.username", System.getenv("SPRING_DATASOURCE_USERNAME"));
    }

    public static String password() {
        return System.getProperty("spring.datasource.password", System.getenv("SPRING_DATASOURCE_PASSWORD"));
    }

    public static String sourceUrl() {
        return System.getProperty("spring.datasource.url", System.getenv("SPRING_DATASOURCE_URL"));
    }

    public static Connection open(String url) throws Exception {
        requireSchemaUrl(url);
        Connection connection = DriverManager.getConnection(url, user(), password());
        try {
            verify(connection);
            return connection;
        } catch (Exception e) {
            connection.close();
            throw e;
        }
    }

    private static void requireSchemaUrl(String url) {
        String prefix = endpoint();
        if (url == null || !url.startsWith(prefix)
                || !url.substring(prefix.length()).matches(SCHEMA + "(?:\\?serverTimezone=UTC)?")) {
            throw new IllegalStateException("Explicit loopback disposable test schema required");
        }
    }

    public static void verify(Connection connection) throws Exception {
        requireSchemaUrl(connection.getMetaData().getURL());
        if (connection.getCatalog() == null || !connection.getCatalog().matches(SCHEMA)) {
            throw new IllegalStateException("Unexpected test schema");
        }
        verifyServer(connection);
    }

    private static void verifyServer(Connection connection) throws Exception {
        String configured = System.getenv("INVITEMAGIC_TEST_MYSQL_DATADIR");
        try (var query = connection.createStatement();
             var result = query.executeQuery("SELECT @@datadir, VERSION()")) {
            if (!result.next() || !result.getString(2).startsWith("8.4.")) {
                throw new IllegalStateException("Disposable MySQL 8.4 required");
            }
            String actual = result.getString(1);
            // The container's random mount path is visible to MySQL only.
            if (configured != null && configured.matches("/invitemagic-ci-[0-9a-f]{32}")) {
                if (actual.equals(configured + "/")) {
                    return;
                }
            } else {
                Path target = Path.of("target").toRealPath();
                Path expected = Path.of(configured == null
                        ? Files.readString(target.resolve("task3-mysql-path.txt")).strip() : configured).toRealPath();
                if (!expected.equals(target) && expected.startsWith(target) && expected.equals(Path.of(actual).toRealPath())) {
                    return;
                }
            }
            throw new IllegalStateException("Unexpected disposable MySQL data directory");
        }
    }

    public static String create(String kind) throws Exception {
        try (var connection = open(sourceUrl())) {
            return createSchema(connection, kind);
        }
    }

    private static String createSchema(Connection connection, String kind) throws Exception {
        if (!kind.matches("[a-z]{1,12}")) {
            throw new IllegalArgumentException("Invalid fixture kind");
        }
        String schema = "invite_task6_" + kind + "_" + UUID.randomUUID().toString().replace("-", "");
        try (var query = connection.createStatement()) {
            query.execute("CREATE DATABASE `" + schema + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        }
        return endpoint() + schema + OPTIONS;
    }

    static String bootstrapSchema() throws Exception {
        // Bootstrap and shutdown require an explicit per-run identity, never the historical marker.
        if (System.getenv("INVITEMAGIC_TEST_MYSQL_DATADIR") == null
                || System.getenv("INVITEMAGIC_TEST_MYSQL_PORT") == null) {
            throw new IllegalStateException("An explicit per-run MySQL port and data directory are required");
        }
        try (var connection = DriverManager.getConnection(endpoint() + OPTIONS, user(), password())) {
            verifyServer(connection);
            return createSchema(connection, "fixture");
        }
    }

    static void shutdown() throws Exception {
        if (System.getenv("INVITEMAGIC_TEST_MYSQL_DATADIR") == null
                || System.getenv("INVITEMAGIC_TEST_MYSQL_PORT") == null) {
            throw new IllegalStateException("An explicit per-run MySQL port and data directory are required");
        }
        try (var connection = DriverManager.getConnection(endpoint() + OPTIONS, user(), password())) {
            verifyServer(connection);
            try (var query = connection.createStatement()) {
                query.execute("SHUTDOWN");
            }
        }
    }
}
