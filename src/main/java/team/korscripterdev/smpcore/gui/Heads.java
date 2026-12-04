package team.korscripterdev.smpcore.gui;

import com.destroystokyo.paper.profile.PlayerProfile;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.List;
import java.util.UUID;

/**
 * Player head items for menus. Uses the profile the server already has; no web requests are made here.
 */
public final class Heads {

    private Heads() {
    }

    public static ItemStack of(Player owner, Component name, List<Component> lore) {
        return withProfile(owner.getPlayerProfile(), name, lore);
    }

    public static ItemStack of(UUID owner, String ownerName, Component name, List<Component> lore) {
        Player online = Bukkit.getPlayer(owner);
        PlayerProfile profile = online != null ? online.getPlayerProfile() : Bukkit.createProfile(owner, ownerName);
        return withProfile(profile, name, lore);
    }

    private static ItemStack withProfile(PlayerProfile profile, Component name, List<Component> lore) {
        ItemStack item = Items.icon(Material.PLAYER_HEAD, name, lore);
        if (item.getItemMeta() instanceof SkullMeta meta) {
            meta.setPlayerProfile(profile);
            item.setItemMeta(meta);
        }
        return item;
    }
}
