package com.invitemagic.auth;

import com.invitemagic.AuthTestInitializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.ContextConfiguration;
import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ContextConfiguration(initializers = AuthTestInitializer.class)
class AuthMigrationTests {
    @Autowired DataSource dataSource;

    @Test void migrationIsAdditiveAndRepeatableWithoutChangingBusinessRows() throws Exception {
        try (Connection connection = dataSource.getConnection(); var statement = connection.createStatement()) {
            com.invitemagic.database.DisposableMysql.verify(connection);
            Map<String, Long> before = counts(connection);
            statement.execute(new ClassPathResource("db/manual/V006__user_accounts.sql")
                    .getContentAsString(StandardCharsets.UTF_8));
            assertEquals(before, counts(connection));
            try (var columns = connection.getMetaData().getColumns(connection.getCatalog(), null, "user_accounts", "customer_id")) {
                assertTrue(columns.next());
            }
        }
    }
    private Map<String, Long> counts(Connection connection) throws Exception {
        Map<String, Long> counts = new LinkedHashMap<>();
        try (var statement = connection.createStatement()) {
            for (String table : List.of("customers", "wedding_events", "invitations", "templates", "user_accounts")) {
                try (var result = statement.executeQuery("select count(*) from " + table)) {
                    result.next(); counts.put(table, result.getLong(1));
                }
            }
        }
        return counts;
    }
}
