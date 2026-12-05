package team.korscripterdev.smpcore.feature.economy;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.ServicePriority;
import team.korscripterdev.smpcore.api.economy.Currency;
import team.korscripterdev.smpcore.player.PlayerLookup;
import team.korscripterdev.smpcore.storage.Database;

import java.util.function.Supplier;

/**
 * Everything that names Vault's classes. Only called after {@link EconomyModule} checked that Vault is running,
 * so a server without Vault never loads them.
 */
final class VaultHook {

    private VaultHook() {
    }

    /**
     * Registers SMPCore's economy with Vault.
     *
     * @return what takes it away again
     */
    static Runnable register(Plugin plugin, EconomyService economy, Database database, PlayerLookup players,
                             Supplier<Currency> currency, Supplier<String[]> names, ServicePriority priority) {
        Economy provider = new VaultEconomyProvider(economy, database, players, currency, names);
        Bukkit.getServicesManager().register(Economy.class, provider, plugin, priority);
        return () -> Bukkit.getServicesManager().unregister(Economy.class, provider);
    }

    /** The economy Vault hands to other plugins now: its name and the plugin that offers it, or null. */
    static String[] activeProvider() {
        RegisteredServiceProvider<Economy> registration = Bukkit.getServicesManager().getRegistration(Economy.class);
        if (registration == null) {
            return null;
        }
        return new String[]{registration.getProvider().getName(), registration.getPlugin().getName(),
                registration.getPriority().name()};
    }
}
