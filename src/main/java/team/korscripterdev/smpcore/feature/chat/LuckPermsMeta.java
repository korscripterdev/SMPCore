package team.korscripterdev.smpcore.feature.chat;

import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.cacheddata.CachedMetaData;
import org.bukkit.entity.Player;

/**
 * Reads prefixes from LuckPerms. Only called after checking that LuckPerms is running, so a server without it
 * never loads LuckPerms' classes. LuckPerms keeps this data cached, so it can be read from the chat thread.
 */
final class LuckPermsMeta {

    private LuckPermsMeta() {
    }

    /** Prefix, suffix and primary group, each possibly null. */
    static String[] meta(Player player) {
        CachedMetaData meta = LuckPermsProvider.get().getPlayerAdapter(Player.class).getMetaData(player);
        return new String[]{meta.getPrefix(), meta.getSuffix(), meta.getPrimaryGroup()};
    }
}
