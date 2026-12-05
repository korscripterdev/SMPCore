package team.korscripterdev.smpcore.bootstrap;

import net.kyori.adventure.key.Key;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The menu shown straight in the pause-screen dialog: the entries of the personal menu and the administration
 * button. That dialog is registered once at startup and is the same for every player, so the entries are known in
 * advance; clicking one asks the server, which checks the feature and the player's permission before opening it.
 */
public final class EscMenu {

    /**
     * One menu entry. {@code id} matches the id of the {@code MainMenu.Entry} the server opens.
     */
    public record Item(String id, String module, String feature, String labelKey) {
    }

    /** In the order of the personal menu. */
    public static final List<Item> ITEMS = List.of(
            new Item("homes", "home", "home.menu-entry", "home.menu"),
            new Item("friends", "friends", "friends.menu-entry", "friends.menu"),
            new Item("chat", "chat", "chat.menu-entry", "chat.menu"),
            new Item("mail", "mail", "mail.menu-entry", "mail.menu"),
            new Item("balance", "economy", "economy.menu-entry", "economy.menu"),
            new Item("teleport", "teleport", "teleport.menu-entry", "tpa.menu"),
            new Item("warps", "teleport", "teleport.warp-list", "teleport.menu-warps"),
            new Item("teleport-settings", "teleport", "teleport.tpa-settings", "tpa.settings-title"),
            new Item("language", "administration", "administration.language-select", "admin.menu.language"),
            new Item("buttons", "administration", "administration.chat-buttons", "interactive.dialog-title"));

    /** Opens the administration section of the personal menu; only staff get past the server's check. */
    public static final Item ADMIN = new Item("admin", "administration", "administration.admin-menu", "menu.admin");

    private static final String OPEN_PREFIX = "open/";

    private EscMenu() {
    }

    public static Key clickKey(Item item) {
        return Key.key("smpcore", OPEN_PREFIX + item.id());
    }

    /** The menu entry id a click from the pause-screen list asks for, if the key is one of ours. */
    public static Optional<String> entryOf(Key key) {
        if (!key.namespace().equals("smpcore") || !key.value().startsWith(OPEN_PREFIX)) {
            return Optional.empty();
        }
        String id = key.value().substring(OPEN_PREFIX.length());
        boolean known = id.equals(ADMIN.id()) || ITEMS.stream().anyMatch(item -> item.id().equals(id));
        return known ? Optional.of(id) : Optional.empty();
    }

    /**
     * Entries of modules that are on (missing from modules.yml means on) and whose feature is not switched off in
     * features.yml.
     */
    public static List<Item> visible(YamlConfiguration modules, YamlConfiguration features) {
        Set<String> disabled = Set.copyOf(features.getStringList("disabled"));
        List<Item> visible = new ArrayList<>();
        for (Item item : ITEMS) {
            if (modules.getBoolean("modules." + item.module(), true) && !disabled.contains(item.feature())) {
                visible.add(item);
            }
        }
        return visible;
    }

    /**
     * Message lookup for the server language at startup: the installed language folder first (so edits apply),
     * then the bundled files of that language, then bundled English.
     *
     * @param installed the data folder's {@code languages} directory, may not exist yet on first start
     * @param bundled   the {@code languages} directory inside the plugin jar
     */
    public static Map<String, String> messages(Path installed, Path bundled, String locale) {
        Map<String, String> messages = new HashMap<>();
        read(installed.resolve(locale), messages);
        read(bundled.resolve(locale), messages);
        read(bundled.resolve("en_us"), messages);
        return messages;
    }

    /** Adds the values of every file in {@code folder}, keeping values already present. */
    private static void read(Path folder, Map<String, String> into) {
        if (!Files.isDirectory(folder)) {
            return;
        }
        List<Path> files;
        try (Stream<Path> list = Files.list(folder)) {
            files = list.filter(p -> p.getFileName().toString().endsWith(".yml")).sorted().toList();
        } catch (IOException e) {
            return;
        }
        for (Path file : files) {
            YamlConfiguration yaml = new YamlConfiguration();
            try {
                yaml.loadFromString(Files.readString(file, StandardCharsets.UTF_8));
            } catch (Exception e) {
                continue; // a broken file is reported by the plugin once it starts
            }
            for (String key : yaml.getKeys(true)) {
                if (yaml.isString(key)) {
                    into.putIfAbsent(key, yaml.getString(key));
                }
            }
        }
    }
}
