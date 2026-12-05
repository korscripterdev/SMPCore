package team.korscripterdev.smpcore.feature.placeholders;

import me.clip.placeholderapi.PlaceholderAPI;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.Plugin;
import team.korscripterdev.smpcore.placeholder.PlaceholderRegistry;

import java.util.List;

/**
 * Everything that names PlaceholderAPI's classes. Only called after {@link PlaceholdersModule} checked that
 * PlaceholderAPI is running, so a server without it never loads them.
 */
final class PlaceholderApiHook {

    private PlaceholderApiHook() {
    }

    /** Registers {@code %smpcore_...%}; returns what removes it again, or null when PlaceholderAPI refused. */
    static Runnable register(Plugin plugin, PlaceholderRegistry registry) {
        Expansion expansion = new Expansion(plugin, registry);
        if (!expansion.register()) {
            return null;
        }
        return expansion::unregister;
    }

    /** Fills in every PlaceholderAPI placeholder, also those of other plugins. */
    static String apply(OfflinePlayer player, String text) {
        return PlaceholderAPI.setPlaceholders(player, text);
    }

    private static final class Expansion extends PlaceholderExpansion {
        private final Plugin plugin;
        private final PlaceholderRegistry registry;

        Expansion(Plugin plugin, PlaceholderRegistry registry) {
            this.plugin = plugin;
            this.registry = registry;
        }

        @Override
        public String getIdentifier() {
            return "smpcore";
        }

        @Override
        public String getAuthor() {
            return String.join(", ", plugin.getPluginMeta().getAuthors());
        }

        @Override
        public String getVersion() {
            return plugin.getPluginMeta().getVersion();
        }

        // SMPCore registers the expansion itself, so a /papi reload must not drop it
        @Override
        public boolean persist() {
            return true;
        }

        @Override
        public List<String> getPlaceholders() {
            return registry.all().stream()
                    .map(e -> "%smpcore_" + e.name() + (e.argument().isEmpty() ? "" : "_<" + e.argument() + ">") + "%")
                    .toList();
        }

        @Override
        public String onRequest(OfflinePlayer player, String params) {
            return registry.resolve(player, params);
        }
    }
}
