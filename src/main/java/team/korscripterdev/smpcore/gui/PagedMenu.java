package team.korscripterdev.smpcore.gui;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import team.korscripterdev.smpcore.localization.Messages;

import java.util.List;
import java.util.function.BiFunction;

/**
 * Builds a list menu with previous and next buttons on the bottom row.
 */
public final class PagedMenu<T> {

    public record Entry(ItemStack icon, ClickHandler handler) {
    }

    private final Messages messages;
    private final String titleKey;
    private final List<T> values;
    private final BiFunction<Player, T, Entry> renderer;
    private final int rows;
    private Runnable back;

    public PagedMenu(Messages messages, String titleKey, List<T> values, int rows, BiFunction<Player, T, Entry> renderer) {
        this.messages = messages;
        this.titleKey = titleKey;
        this.values = List.copyOf(values);
        this.rows = Math.max(2, Math.min(6, rows));
        this.renderer = renderer;
    }

    public PagedMenu<T> back(Runnable back) {
        this.back = back;
        return this;
    }

    public void open(Player player, int page) {
        int perPage = (rows - 1) * 9;
        int pages = Math.max(1, (values.size() + perPage - 1) / perPage);
        int current = Math.max(0, Math.min(page, pages - 1));
        Component title = messages.render(player, titleKey,
                Placeholder.unparsed("page", String.valueOf(current + 1)), Placeholder.unparsed("pages", String.valueOf(pages)));
        ChestMenu menu = new ChestMenu(rows, title);
        int start = current * perPage;
        for (int i = 0; i < perPage && start + i < values.size(); i++) {
            Entry entry = renderer.apply(player, values.get(start + i));
            menu.set(i, entry.icon(), entry.handler());
        }
        int bottom = (rows - 1) * 9;
        if (values.isEmpty()) {
            menu.set(4, Items.icon(Material.BARRIER, messages.render(player, "menu.empty"), List.of()), null);
        }
        if (current > 0) {
            menu.set(bottom + 3, Items.icon(Material.ARROW, messages.render(player, "menu.previous"), List.of()),
                    (p, click) -> open(p, current - 1));
        }
        if (current < pages - 1) {
            menu.set(bottom + 5, Items.icon(Material.ARROW, messages.render(player, "menu.next"), List.of()),
                    (p, click) -> open(p, current + 1));
        }
        if (back != null) {
            menu.set(bottom, Items.icon(Material.OAK_DOOR, messages.render(player, "menu.back"), List.of()),
                    (p, click) -> back.run());
        }
        menu.set(bottom + 8, Items.icon(Material.BARRIER, messages.render(player, "menu.close"), List.of()),
                (p, click) -> p.closeInventory());
        menu.open(player);
    }
}
