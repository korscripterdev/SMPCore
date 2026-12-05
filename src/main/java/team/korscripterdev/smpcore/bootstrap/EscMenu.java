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
 * button, and the registry slots that carry it.
 *
 * <p>The pause screen shows a dialog from the client's copy of the dialog registry, and that copy is sent to each
 * connection separately while the player connects. So the server registers several slots ({@link #slotKey}), all
 * holding the menu in the server language, and while a player connects each slot is rewritten with that player's
 * menu in one language. The pause-screen tag then names the slot of the player's language, and a language change
 * later only resends that tag, which the client accepts during play.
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
            new Item("party", "party", "party.menu-entry", "party.menu"),
            new Item("guild", "guild", "guild.menu-entry", "guild.menu"),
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

    /** Slots beyond the languages present at startup, for languages added while the server runs. */
    public static final int SPARE_SLOTS = 8;
    private static final String SLOT_PATH = "menu";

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

    /** The registry key of slot {@code index}: {@code smpcore:menu}, then {@code smpcore:menu/1} and so on. */
    public static Key slotKey(int index) {
        return Key.key("smpcore", index == 0 ? SLOT_PATH : SLOT_PATH + "/" + index);
    }

    /** The slot number of a registry key, or -1 when the key is not one of the slots. */
    public static int slotIndex(String namespace, String path) {
        if (!namespace.equals("smpcore")) {
            return -1;
        }
        if (path.equals(SLOT_PATH)) {
            return 0;
        }
        if (!path.startsWith(SLOT_PATH + "/")) {
            return -1;
        }
        try {
            int index = Integer.parseInt(path.substring(SLOT_PATH.length() + 1));
            return index > 0 ? index : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** How many slots to register for the languages found at startup. */
    public static int slotCount(int languages) {
        return Math.max(1, languages) + SPARE_SLOTS;
    }

    /**
     * Which language each slot carries for one player: the available languages in order, and when there are more
     * languages than slots, the player's own language takes the last slot so it is never left out.
     */
    public static List<String> assignSlots(List<String> languages, int slots, String current) {
        List<String> assigned = new ArrayList<>(languages.subList(0, Math.min(slots, languages.size())));
        if (!assigned.contains(current) && languages.contains(current) && !assigned.isEmpty()) {
            assigned.set(assigned.size() - 1, current);
        }
        return assigned;
    }

    /**
     * A dialog tag with the slots replaced by the one slot to show, or null when the tag holds no slot. Other
     * plugins' dialogs in the same tag stay where they are.
     *
     * @param tag   network ids of the dialogs in the tag
     * @param slots network ids of all slots
     */
    public static int[] retarget(int[] tag, Set<Integer> slots, int target) {
        List<Integer> kept = new ArrayList<>();
        boolean found = false;
        for (int id : tag) {
            if (slots.contains(id)) {
                found = true;
            } else {
                kept.add(id);
            }
        }
        if (!found) {
            return null;
        }
        kept.add(target);
        return kept.stream().mapToInt(Integer::intValue).toArray();
    }

    /** The languages present at startup: folders in the installed and in the bundled language directories. */
    public static Set<String> languages(Path installed, Path bundled) {
        Set<String> found = new java.util.TreeSet<>();
        for (Path root : List.of(installed, bundled)) {
            if (!Files.isDirectory(root)) {
                continue;
            }
            try (Stream<Path> list = Files.list(root)) {
                list.filter(Files::isDirectory).map(p -> p.getFileName().toString().replace("/", ""))
                        .filter(name -> name.matches("[a-z]{2,3}_[a-z0-9]{2,4}")).forEach(found::add);
            } catch (IOException ignored) {
                // counted as fewer languages; spare slots cover the rest
            }
        }
        return found;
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
