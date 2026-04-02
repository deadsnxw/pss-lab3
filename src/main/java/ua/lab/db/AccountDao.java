package ua.lab.db;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

public class AccountDao {

    private final DataSource dataSource;

    public AccountDao(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public boolean transferFunds(long fromId, long toId, BigDecimal amount) throws OptimisticLockException {
        String selectSql = "SELECT balance, version FROM accounts WHERE id = ?";
        String updateSql = "UPDATE accounts SET balance = ?, version = version + 1 WHERE id = ? AND version = ?";

        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            conn.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);

            try {
                long fromVersion, toVersion;
                BigDecimal fromBalance, toBalance;

                try (PreparedStatement ps = conn.prepareStatement(selectSql)) {
                    ps.setLong(1, fromId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new RuntimeException("Account not found: " + fromId);
                        fromBalance = rs.getBigDecimal("balance");
                        fromVersion = rs.getLong("version");
                    }
                    ps.setLong(1, toId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new RuntimeException("Account not found: " + toId);
                        toBalance = rs.getBigDecimal("balance");
                        toVersion = rs.getLong("version");
                    }
                }

                if (fromBalance.compareTo(amount) < 0) {
                    conn.rollback();
                    return false;
                }

                try (PreparedStatement ps = conn.prepareStatement(updateSql)) {
                    ps.setBigDecimal(1, fromBalance.subtract(amount));
                    ps.setLong(2, fromId);
                    ps.setLong(3, fromVersion);
                    if (ps.executeUpdate() == 0) {
                        conn.rollback();
                        throw new OptimisticLockException("Conflict on account " + fromId);
                    }

                    ps.setBigDecimal(1, toBalance.add(amount));
                    ps.setLong(2, toId);
                    ps.setLong(3, toVersion);
                    if (ps.executeUpdate() == 0) {
                        conn.rollback();
                        throw new OptimisticLockException("Conflict on account " + toId);
                    }
                }

                conn.commit();
                return true;

            } catch (OptimisticLockException e) {
                try { conn.rollback(); } catch (SQLException ignored) {}
                throw e;
            } catch (Exception e) {
                try { conn.rollback(); } catch (SQLException ignored) {}
                throw new RuntimeException(e);
            }
        } catch (OptimisticLockException e) {
            throw e;
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    public BigDecimal getBalance(long accountId) {
        String sql = "SELECT balance FROM accounts WHERE id = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, accountId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new RuntimeException("Account not found: " + accountId);
                return rs.getBigDecimal("balance");
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    public BigDecimal getTotalBalance() {
        String sql = "SELECT SUM(balance) FROM accounts";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            rs.next();
            return rs.getBigDecimal(1);
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    public static class OptimisticLockException extends Exception {
        public OptimisticLockException(String msg) { super(msg); }
    }
}