package team.korscripterdev.smpcore.feature.economy;

import team.korscripterdev.smpcore.api.economy.EconomyResult;
import team.korscripterdev.smpcore.storage.Migration;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * SQL for accounts and the transaction log. Every method expects to run on the database thread and,
 * for changes, inside a transaction opened by the caller.
 */
final class EconomyStore {

    static final List<Migration> MIGRATIONS = List.of(Migration.of(1,
            "CREATE TABLE economy_accounts (owner TEXT NOT NULL, currency TEXT NOT NULL, balance INTEGER NOT NULL, "
                    + "PRIMARY KEY (owner, currency))",
            "CREATE INDEX economy_accounts_rank ON economy_accounts(currency, balance DESC)",
            "CREATE TABLE economy_transactions (id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER NOT NULL, type TEXT NOT NULL, "
                    + "source TEXT, target TEXT, currency TEXT NOT NULL, amount INTEGER NOT NULL, fee INTEGER NOT NULL DEFAULT 0, "
                    + "actor TEXT, reason TEXT)",
            "CREATE INDEX economy_transactions_source ON economy_transactions(source, time)",
            "CREATE INDEX economy_transactions_target ON economy_transactions(target, time)"));

    record Transaction(long id, long time, String type, String source, String target, String currency, long amount,
                       long fee, String actor, String reason) {
    }

    record Ranked(UUID owner, long balance) {
    }

    private EconomyStore() {
    }

    /** Returns the balance, creating the account with the starting balance on first use. */
    static long balance(Connection c, UUID owner, String currency, long startingBalance) throws SQLException {
        try (PreparedStatement select = c.prepareStatement("SELECT balance FROM economy_accounts WHERE owner = ? AND currency = ?")) {
            select.setString(1, owner.toString());
            select.setString(2, currency);
            try (ResultSet rs = select.executeQuery()) {
                if (rs.next()) {
                    return rs.getLong(1);
                }
            }
        }
        try (PreparedStatement insert = c.prepareStatement("INSERT INTO economy_accounts(owner, currency, balance) VALUES(?, ?, ?)")) {
            insert.setString(1, owner.toString());
            insert.setString(2, currency);
            insert.setLong(3, startingBalance);
            insert.executeUpdate();
        }
        return startingBalance;
    }

    static void setBalance(Connection c, UUID owner, String currency, long balance) throws SQLException {
        try (PreparedStatement update = c.prepareStatement(
                "INSERT INTO economy_accounts(owner, currency, balance) VALUES(?, ?, ?) "
                        + "ON CONFLICT(owner, currency) DO UPDATE SET balance = excluded.balance")) {
            update.setString(1, owner.toString());
            update.setString(2, currency);
            update.setLong(3, balance);
            update.executeUpdate();
        }
    }

    static void log(Connection c, String type, UUID source, UUID target, String currency, long amount, long fee,
                    String actor, String reason) throws SQLException {
        try (PreparedStatement insert = c.prepareStatement(
                "INSERT INTO economy_transactions(time, type, source, target, currency, amount, fee, actor, reason) "
                        + "VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            insert.setLong(1, System.currentTimeMillis());
            insert.setString(2, type);
            insert.setString(3, source == null ? null : source.toString());
            insert.setString(4, target == null ? null : target.toString());
            insert.setString(5, currency);
            insert.setLong(6, amount);
            insert.setLong(7, fee);
            insert.setString(8, actor);
            insert.setString(9, reason);
            insert.executeUpdate();
        }
    }

    /** Applies a signed change, refusing to go below zero or above the maximum. */
    static EconomyResult change(Connection c, UUID owner, String currency, long starting, long max, long delta) throws SQLException {
        long balance = balance(c, owner, currency, starting);
        long updated;
        try {
            updated = Math.addExact(balance, delta);
        } catch (ArithmeticException e) {
            return new EconomyResult(EconomyResult.Status.LIMIT_EXCEEDED, balance, 0);
        }
        if (updated < 0) {
            return new EconomyResult(EconomyResult.Status.INSUFFICIENT_FUNDS, balance, 0);
        }
        if (updated > max) {
            return new EconomyResult(EconomyResult.Status.LIMIT_EXCEEDED, balance, 0);
        }
        setBalance(c, owner, currency, updated);
        return new EconomyResult(EconomyResult.Status.SUCCESS, updated, 0);
    }

    static List<Ranked> top(Connection c, String currency, int offset, int limit) throws SQLException {
        List<Ranked> result = new ArrayList<>();
        try (PreparedStatement select = c.prepareStatement(
                "SELECT owner, balance FROM economy_accounts WHERE currency = ? ORDER BY balance DESC, owner LIMIT ? OFFSET ?")) {
            select.setString(1, currency);
            select.setInt(2, limit);
            select.setInt(3, offset);
            try (ResultSet rs = select.executeQuery()) {
                while (rs.next()) {
                    result.add(new Ranked(UUID.fromString(rs.getString(1)), rs.getLong(2)));
                }
            }
        }
        return result;
    }

    static long total(Connection c, String currency) throws SQLException {
        try (PreparedStatement select = c.prepareStatement("SELECT COALESCE(SUM(balance), 0), COUNT(*) FROM economy_accounts WHERE currency = ?")) {
            select.setString(1, currency);
            try (ResultSet rs = select.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }

    static List<Transaction> history(Connection c, UUID owner, int offset, int limit) throws SQLException {
        List<Transaction> result = new ArrayList<>();
        try (PreparedStatement select = c.prepareStatement(
                "SELECT id, time, type, source, target, currency, amount, fee, actor, reason FROM economy_transactions "
                        + "WHERE source = ? OR target = ? ORDER BY id DESC LIMIT ? OFFSET ?")) {
            select.setString(1, owner.toString());
            select.setString(2, owner.toString());
            select.setInt(3, limit);
            select.setInt(4, offset);
            try (ResultSet rs = select.executeQuery()) {
                while (rs.next()) {
                    result.add(new Transaction(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getString(5),
                            rs.getString(6), rs.getLong(7), rs.getLong(8), rs.getString(9), rs.getString(10)));
                }
            }
        }
        return result;
    }
}
