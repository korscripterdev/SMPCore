package team.korscripterdev.smpcore.api.chat;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;

/**
 * Provided by the chat module while it is enabled: the prefix, suffix and group a player has in chat, from
 * LuckPerms, Vault or SMPCore's own list as the chat settings decide. Call from the main thread; values can
 * depend on the player's permissions, so they are only known for players who are online.
 */
public interface PlayerMeta {

    /** The prefix, or an empty component when the player has none or prefixes are switched off. */
    Component prefix(Player player);

    /** The suffix, or an empty component when the player has none or prefixes are switched off. */
    Component suffix(Player player);

    /** The group name, or an empty string when unknown. */
    String group(Player player);
}
