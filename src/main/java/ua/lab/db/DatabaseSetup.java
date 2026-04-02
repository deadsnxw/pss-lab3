package ua.lab.db;

import org.h2.jdbcx.JdbcConnectionPool;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

public class DatabaseSetup {

    private static final String JDBC_URL =
        "jdbc:h2:mem:testdb;DB_CLOSE_DELAY=-1;LOCK_MODE=3";

    private static JdbcConnectionPool pool;

    public static DataSource getDataSource() {
        if (pool == null) {
            synchronized (DatabaseSetup.class) {
                if (pool == null) {
                    pool = JdbcConnectionPool.create(JDBC_URL, "sa", "");
                    pool.setMaxConnections(50);
                    initSchema();
                }
            }
        }
        return pool;
    }

    private static void initSchema() {
        String createTable = """
            CREATE TABLE IF NOT EXISTS accounts (
                id      BIGINT PRIMARY KEY AUTO_INCREMENT,
                owner   VARCHAR(100) NOT NULL,
                balance DECIMAL(19,4) NOT NULL DEFAULT 0.0000,
                version BIGINT NOT NULL DEFAULT 0
            )
            """;

        String createIndex = """
            CREATE INDEX IF NOT EXISTS idx_accounts_owner ON accounts(owner)
            """;

        try (Connection conn = pool.getConnection();
             Statement stmt = conn.createStatement()) {
            stmt.execute(createTable);
            stmt.execute(createIndex);
            System.out.println("[DB] Schema initialized.");
        } catch (SQLException e) {
            throw new RuntimeException("Failed to initialize schema", e);
        }
    }

    public static void seedAccounts(int count) {
        try (Connection conn = pool.getConnection()) {
            conn.setAutoCommit(false);

            try (Statement stmt = conn.createStatement()) {
                stmt.execute("TRUNCATE TABLE accounts");
                stmt.execute("ALTER TABLE accounts ALTER COLUMN id RESTART WITH 1");
            }

            String insert = "INSERT INTO accounts (owner, balance) VALUES (?, 10000.0000)";
            try (var ps = conn.prepareStatement(insert)) {
                for (int i = 0; i < count; i++) {
                    ps.setString(1, "Account-" + i);
                    ps.addBatch();
                }
                ps.executeBatch();
            }
            conn.commit();
            System.out.printf("[DB] Seeded %d accounts.%n", count);
        } catch (SQLException e) {
            throw new RuntimeException("Failed to seed accounts", e);
        }
    }

    public static void close() {
        if (pool != null) {
            pool.dispose();
        }
    }
}