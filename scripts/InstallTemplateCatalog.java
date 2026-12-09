import com.invitemagic.template.TemplateCatalogResources;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.HashSet;
import java.util.Properties;
import java.util.Set;

/** Reviewed catalog release step. Resource verification also runs independently of MySQL. */
class InstallTemplateCatalog {
    public static void main(String... args) throws Exception {
        if (args.length != 1 || !Set.of("verify", "inspect", "apply").contains(args[0]))
            throw new IllegalArgumentException("Specify verify, inspect or apply");
        String mode = args[0];
        TemplateCatalogResources.verifyBundled();
        System.out.println("Verified bundled resources for " + new java.util.TreeSet<>(TemplateCatalogResources.expectedCodes()));
        if (mode.equals("verify")) return;

        String url = required("catalog.jdbc.url");
        var credentials = new Properties();
        if (Files.isRegularFile(Path.of(".invitemagic-local.properties")) &&
                url.startsWith("jdbc:mysql://127.0.0.1:3306/invitemagic?")) {
            try (var input = Files.newInputStream(Path.of(".invitemagic-local.properties"))) {
                credentials.load(input);
            }
        }
        String user = System.getenv().getOrDefault("INVITEMAGIC_DB_USERNAME", credentials.getProperty("INVITEMAGIC_DB_USERNAME"));
        String password = System.getenv().getOrDefault("INVITEMAGIC_DB_PASSWORD", credentials.getProperty("INVITEMAGIC_DB_PASSWORD"));
        try (var connection = DriverManager.getConnection(url, user, password)) {
            connection.setReadOnly(mode.equals("inspect"));
            try (var query = connection.createStatement();
                 var identity = query.executeQuery("SELECT DATABASE(), @@server_uuid, @@hostname, @@port, CURRENT_USER()")) {
                identity.next();
                String database = identity.getString(1);
                String uuid = identity.getString(2);
                System.out.printf("Database %s, server UUID %s, host %s, port %d, account %s%n",
                        database, uuid, identity.getString(3), identity.getInt(4), identity.getString(5));
                if (mode.equals("apply") && (!required("catalog.expected.database").equals(database)
                        || !required("catalog.expected.uuid").equalsIgnoreCase(uuid))) {
                    throw new IllegalStateException("Database or server UUID differs from the approved target");
                }
            }
            if (mode.equals("inspect")) {
                inventory(connection);
                return;
            }
            connection.setAutoCommit(false);
            try (var query = connection.createStatement()) {
                try (var indexes = query.executeQuery("""
                        SELECT INDEX_NAME FROM information_schema.STATISTICS
                        WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='templates' AND NON_UNIQUE=0
                        GROUP BY INDEX_NAME
                        HAVING COUNT(*)=1 AND MAX(COLUMN_NAME)='template_code' AND COUNT(SUB_PART)=0
                        """)) {
                    if (!indexes.next()) throw new IllegalStateException("Expected a full unique key on templates.template_code");
                }
                query.executeUpdate(Files.readString(Path.of("docs/sql/INVITEMAGIC_TEMPLATE_CATALOG_SEED.sql")));
                var codes = inventory(connection);
                if (!codes.containsAll(TemplateCatalogResources.expectedCodes()))
                    throw new IllegalStateException("Seed could not install the exact canonical codes. Review existing code spellings.");
                connection.commit();
            } catch (Exception failure) {
                connection.rollback();
                throw failure;
            }
            System.out.println("Catalog initialized");
        }
    }

    private static Set<String> inventory(Connection connection) throws Exception {
        var codes = new HashSet<String>();
        try (var query = connection.createStatement();
             var rows = query.executeQuery("SELECT id,template_code,template_name,category,active FROM templates ORDER BY template_code")) {
            while (rows.next()) {
                codes.add(rows.getString(2));
                System.out.printf("%d | %s | %s | %s | active=%b%n",
                        rows.getLong(1), rows.getString(2), rows.getString(3), rows.getString(4), rows.getBoolean(5));
            }
        }
        return codes;
    }

    private static String required(String key) {
        String value = System.getProperty(key);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Specify -D" + key);
        return value;
    }
}
