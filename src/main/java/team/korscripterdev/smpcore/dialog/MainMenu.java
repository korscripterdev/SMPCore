package team.korscripterdev.smpcore.dialog;

import io.papermc.paper.registry.data.dialog.ActionButton;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import team.korscripterdev.smpcore.localization.Messages;
import team.korscripterdev.smpcore.permission.PermissionService;
import team.korscripterdev.smpcore.registry.FeatureRegistry;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * The per-player menu opened from the pause screen or /smpcore menu. Modules contribute entries; each
 * player only sees entries whose feature is active and whose permission they hold.
 */
public final class MainMenu {

    public enum Section { PLAYER, ADMIN }

    public record Entry(String id, Section section, int order, String feature, String permission,
                        Function<Player, Component> label, Function<Player, Component> tooltip,
                        Consumer<Player> action) {
    }

    private final Map<String, Entry> entries = new ConcurrentHashMap<>();
    private final Dialogs dialogs;
    private final Messages messages;
    private final PermissionService permissions;
    private final FeatureRegistry features;

    public MainMenu(Dialogs dialogs, Messages messages, PermissionService permissions, FeatureRegistry features) {
        this.dialogs = dialogs;
        this.messages = messages;
        this.permissions = permissions;
        this.features = features;
    }

    public void add(Entry entry) {
        entries.put(entry.id(), entry);
    }

    public void remove(String id) {
        entries.remove(id);
    }

    public List<Entry> visible(Player player, Section section) {
        return visible(section, node -> permissions.has(player, node));
    }

    /**
     * Entries of a section whose feature is active and whose permission {@code allowed} grants, in menu order.
     * The pause-screen menu uses this with permissions guessed before the player has joined.
     */
    public List<Entry> visible(Section section, Predicate<String> allowed) {
        List<Entry> visible = new ArrayList<>();
        for (Entry entry : entries.values()) {
            if (entry.section() == section && features.isActive(entry.feature()) && allowed.test(entry.permission())) {
                visible.add(entry);
            }
        }
        visible.sort(Comparator.comparingInt(Entry::order).thenComparing(Entry::id));
        return visible;
    }

    public void open(Player player) {
        open(player, Section.PLAYER);
    }

    /**
     * Opens one entry directly, as the pause-screen menu does. That menu is built while the player connects, from
     * guessed permissions, so the feature and the permission are checked again here.
     */
    public void openEntry(Player player, String id) {
        if (id.equals("admin")) {
            if (visible(player, Section.ADMIN).isEmpty()) {
                messages.send(player, "menu.unavailable");
            } else {
                open(player, Section.ADMIN);
            }
            return;
        }
        Entry entry = entries.get(id);
        if (entry == null || !features.isActive(entry.feature()) || !permissions.has(player, entry.permission())) {
            messages.send(player, "menu.unavailable");
            return;
        }
        entry.action().accept(player);
    }

    public void open(Player player, Section section) {
        List<ActionButton> buttons = new ArrayList<>();
        for (Entry entry : visible(player, section)) {
            buttons.add(dialogs.button(player, entry.label().apply(player), entry.tooltip().apply(player), p -> {
                // permissions may have changed while the dialog was open
                if (features.isActive(entry.feature()) && permissions.has(p, entry.permission())) {
                    entry.action().accept(p);
                } else {
                    messages.send(p, "command.no-permission");
                }
            }));
        }
        if (section == Section.PLAYER && !visible(player, Section.ADMIN).isEmpty()) {
            buttons.add(dialogs.button(player, messages.render(player, "menu.admin"),
                    messages.render(player, "menu.admin-tooltip"), p -> open(p, Section.ADMIN)));
        }
        if (section == Section.ADMIN) {
            buttons.add(dialogs.button(player, messages.render(player, "menu.back"), Component.empty(), this::open));
        }
        String titleKey = section == Section.ADMIN ? "menu.admin-title" : "menu.title";
        List<Component> body = buttons.isEmpty() ? List.of(messages.render(player, "menu.nothing")) : List.of();
        dialogs.showMenu(player, messages.render(player, titleKey), body, buttons, 2);
    }
}
