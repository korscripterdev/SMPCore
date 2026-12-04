package team.korscripterdev.smpcore.feature.chat;

import java.util.Locale;
import java.util.UUID;

/**
 * A chat channel. {@code range} is in blocks; 0 means the whole server. Configured channels come from
 * config.yml, custom channels are created in game and stored in the database.
 */
record ChatChannel(
        String id,
        String letter,
        String color,
        String format,
        String permission,
        int range,
        boolean sameWorld,
        boolean autoJoin,
        boolean leavable,
        String passwordHash,
        UUID owner,
        boolean custom) {

    String key() {
        return id.toLowerCase(Locale.ROOT);
    }

    boolean hasPassword() {
        return passwordHash != null && !passwordHash.isEmpty();
    }

    /** Salted with the channel id so equal passwords on different channels hash differently. */
    static String hash(String channelId, String password) {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            String salted = channelId.toLowerCase(Locale.ROOT) + ":" + password;
            byte[] bytes = digest.digest(salted.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(bytes);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
