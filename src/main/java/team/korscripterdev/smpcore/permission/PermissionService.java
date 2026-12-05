package team.korscripterdev.smpcore.permission;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.RegisteredServiceProvider;
import team.korscripterdev.smpcore.security.SuperAdmins;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Permission checks used by every command, menu and dialog action. Super administrators pass every
 * SMPCore check when superadmins.yml allows it; other plugins' permissions are not affected.
 */
public final class PermissionService {

    public static final String ROOT = "smpcore.";

    private final SuperAdmins superAdmins;
    private final List<Permission> registered = new ArrayList<>();

    public PermissionService(SuperAdmins superAdmins) {
        this.superAdmins = superAdmins;
    }

    public boolean has(CommandSender sender, String node) {
        if (node == null || node.isEmpty()) {
            return true;
        }
        if (sender instanceof Player player && node.startsWith(ROOT)
                && superAdmins.grantsAllPermissions() && superAdmins.isSuperAdmin(player.getUniqueId())) {
            return true;
        }
        return sender.hasPermission(node);
    }

    /**
     * Whether a player who is still connecting is expected to have a permission. Permissions can only be asked once
     * the player has joined, so this guesses: a grant reported by Vault's permission plugin (LuckPerms keeps a
     * connecting player loaded), else what was seen last time, else the permission's default for an operator or not.
     * Vault's "no" is not trusted, because it also means "not set" there, where the default would apply.
     *
     * @param lastSeen results of earlier {@link #has} checks for this player, may be empty
     */
    public boolean predict(UUID player, String node, Map<String, Boolean> lastSeen) {
        if (node == null || node.isEmpty()) {
            return true;
        }
        if (node.startsWith(ROOT) && superAdmins.grantsAllPermissions() && superAdmins.isSuperAdmin(player)) {
            return true;
        }
        OfflinePlayer offline = Bukkit.getOfflinePlayer(player);
        if (vaultGrants(offline, node)) {
            return true;
        }
        Boolean seen = lastSeen.get(node);
        if (seen != null) {
            return seen;
        }
        Permission permission = Bukkit.getPluginManager().getPermission(node);
        PermissionDefault def = permission == null ? Permission.DEFAULT_PERMISSION : permission.getDefault();
        return def.getValue(offline.isOp());
    }

    /** Vault is optional and not compiled against, so it is looked up by name. */
    private static boolean vaultGrants(OfflinePlayer player, String node) {
        try {
            for (Class<?> service : Bukkit.getServicesManager().getKnownServices()) {
                if (!service.getName().equals("net.milkbowl.vault.permission.Permission")) {
                    continue;
                }
                RegisteredServiceProvider<?> registration = Bukkit.getServicesManager().getRegistration(service);
                if (registration == null) {
                    return false;
                }
                Object provider = registration.getProvider();
                // Vault's own fallback only knows online players
                if ("SuperPerms".equals(service.getMethod("getName").invoke(provider))) {
                    return false;
                }
                Object result = service.getMethod("playerHas", String.class, OfflinePlayer.class, String.class)
                        .invoke(provider, null, player, node);
                return Boolean.TRUE.equals(result);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
        return false;
    }

    public boolean isSuperAdmin(CommandSender sender) {
        return sender instanceof Player player && superAdmins.isSuperAdmin(player.getUniqueId());
    }

    /**
     * Finds the highest {@code prefix.<number>} permission a player has, e.g. {@code smpcore.home.limit.5}.
     * {@code prefix.unlimited} returns {@link Integer#MAX_VALUE}.
     */
    public int numericLimit(Player player, String prefix, int fallback) {
        if (has(player, prefix + ".unlimited") && (isSuperAdmin(player) || player.hasPermission(prefix + ".unlimited"))) {
            return Integer.MAX_VALUE;
        }
        int best = -1;
        String start = prefix + ".";
        for (PermissionAttachmentInfo info : player.getEffectivePermissions()) {
            if (!info.getValue() || !info.getPermission().startsWith(start)) {
                continue;
            }
            try {
                best = Math.max(best, Integer.parseInt(info.getPermission().substring(start.length())));
            } catch (NumberFormatException ignored) {
                // other child nodes such as prefix.bypass
            }
        }
        return best < 0 ? fallback : best;
    }

    public void register(String node, String description, PermissionDefault def, Map<String, Boolean> children) {
        PluginManager manager = Bukkit.getPluginManager();
        if (manager.getPermission(node) != null) {
            return;
        }
        Permission permission = new Permission(node, description, def, children);
        manager.addPermission(permission);
        registered.add(permission);
    }

    public void unregisterAll() {
        PluginManager manager = Bukkit.getPluginManager();
        for (Permission permission : registered) {
            manager.removePermission(permission);
        }
        registered.clear();
    }
}
