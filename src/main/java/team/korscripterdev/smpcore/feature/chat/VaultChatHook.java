package team.korscripterdev.smpcore.feature.chat;

import net.milkbowl.vault.chat.Chat;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.RegisteredServiceProvider;

/**
 * Reads prefixes through Vault's chat service, which permission plugins other than LuckPerms offer. Only
 * called after checking that Vault is running.
 */
final class VaultChatHook {

    private VaultChatHook() {
    }

    static boolean available() {
        return Bukkit.getServicesManager().getRegistration(Chat.class) != null;
    }

    /** Prefix, suffix and primary group, each possibly null; null when no chat service is registered. */
    static String[] meta(Player player) {
        RegisteredServiceProvider<Chat> registration = Bukkit.getServicesManager().getRegistration(Chat.class);
        if (registration == null) {
            return null;
        }
        Chat chat = registration.getProvider();
        return new String[]{chat.getPlayerPrefix(player), chat.getPlayerSuffix(player), chat.getPrimaryGroup(player)};
    }
}
