package team.korscripterdev.smpcore.feature.mail;

import team.korscripterdev.smpcore.storage.Database;
import team.korscripterdev.smpcore.storage.Migration;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Mail with optional items. Items are stored as Paper's versioned item bytes, so they survive server upgrades.
 * Item data is only ever replaced by what is left after a claim, never deleted while something is left.
 */
final class MailStore {

    static final List<Migration> MIGRATIONS = List.of(Migration.of(1,
            "CREATE TABLE mail (id INTEGER PRIMARY KEY AUTOINCREMENT, sender TEXT, sender_name TEXT NOT NULL, recipient TEXT NOT NULL, "
                    + "message TEXT, items BLOB, item_count INTEGER NOT NULL DEFAULT 0, created INTEGER NOT NULL, "
                    + "read INTEGER NOT NULL DEFAULT 0)",
            "CREATE INDEX mail_recipient ON mail(recipient)"));

    record Mail(long id, UUID sender, String senderName, UUID recipient, String message, byte[] items, int itemCount,
                long created, boolean read) {

        boolean hasItems() {
            return itemCount > 0 && items != null;
        }
    }

    private final Database database;

    MailStore(Database database) {
        this.database = database;
    }

    CompletableFuture<Long> send(UUID sender, String senderName, UUID recipient, String message, byte[] items, int itemCount) {
        return database.query(c -> {
            try (PreparedStatement s = c.prepareStatement("INSERT INTO mail(sender, sender_name, recipient, message, items, item_count, created) "
                    + "VALUES(?, ?, ?, ?, ?, ?, ?)", Statement.RETURN_GENERATED_KEYS)) {
                s.setString(1, sender == null ? null : sender.toString());
                s.setString(2, senderName);
                s.setString(3, recipient.toString());
                s.setString(4, message);
                s.setBytes(5, items);
                s.setInt(6, itemCount);
                s.setLong(7, System.currentTimeMillis());
                s.executeUpdate();
                try (ResultSet keys = s.getGeneratedKeys()) {
                    return keys.next() ? keys.getLong(1) : -1L;
                }
            }
        });
    }

    CompletableFuture<List<Mail>> inbox(UUID recipient) {
        return database.query(c -> {
            List<Mail> mails = new ArrayList<>();
            try (PreparedStatement s = c.prepareStatement("SELECT id, sender, sender_name, message, items, item_count, created, read "
                    + "FROM mail WHERE recipient = ? ORDER BY id DESC")) {
                s.setString(1, recipient.toString());
                try (ResultSet rs = s.executeQuery()) {
                    while (rs.next()) {
                        String sender = rs.getString(2);
                        mails.add(new Mail(rs.getLong(1), sender == null ? null : UUID.fromString(sender), rs.getString(3), recipient,
                                rs.getString(4), rs.getBytes(5), rs.getInt(6), rs.getLong(7), rs.getInt(8) != 0));
                    }
                }
            }
            return mails;
        });
    }

    CompletableFuture<int[]> counts(UUID recipient) {
        return database.query(c -> {
            try (PreparedStatement s = c.prepareStatement("SELECT COUNT(*), SUM(CASE WHEN read = 0 THEN 1 ELSE 0 END), "
                    + "SUM(CASE WHEN item_count > 0 THEN 1 ELSE 0 END) FROM mail WHERE recipient = ?")) {
                s.setString(1, recipient.toString());
                try (ResultSet rs = s.executeQuery()) {
                    return rs.next() ? new int[]{rs.getInt(1), rs.getInt(2), rs.getInt(3)} : new int[]{0, 0, 0};
                }
            }
        });
    }

    CompletableFuture<Void> markRead(long id) {
        return database.query(c -> {
            try (PreparedStatement s = c.prepareStatement("UPDATE mail SET read = 1 WHERE id = ?")) {
                s.setLong(1, id);
                s.executeUpdate();
            }
            return null;
        });
    }

    /** Replaces the items of a mail with what is left after a claim. */
    CompletableFuture<Void> setItems(long id, byte[] items, int itemCount) {
        return database.query(c -> {
            try (PreparedStatement s = c.prepareStatement("UPDATE mail SET items = ?, item_count = ?, read = 1 WHERE id = ?")) {
                s.setBytes(1, itemCount == 0 ? null : items);
                s.setInt(2, itemCount);
                s.setLong(3, id);
                s.executeUpdate();
            }
            return null;
        });
    }

    /** Deletes a mail only if it holds no items. */
    CompletableFuture<Boolean> delete(long id) {
        return database.query(c -> {
            try (PreparedStatement s = c.prepareStatement("DELETE FROM mail WHERE id = ? AND item_count = 0")) {
                s.setLong(1, id);
                return s.executeUpdate() > 0;
            }
        });
    }

    /** Deletes read mail without items; mail that still holds items is always kept. */
    CompletableFuture<Integer> clearRead(UUID recipient) {
        return database.query(c -> {
            try (PreparedStatement s = c.prepareStatement("DELETE FROM mail WHERE recipient = ? AND read = 1 AND item_count = 0")) {
                s.setString(1, recipient.toString());
                return s.executeUpdate();
            }
        });
    }
}
