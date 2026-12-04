package team.korscripterdev.smpcore.gui;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;

/**
 * A read-only chest menu. Items cannot be taken out; clicks run the handler bound to the slot.
 * Handlers must check permissions themselves, since a menu may stay open after permissions change.
 */
public final class ChestMenu implements InventoryHolder {

    private final Inventory inventory;
    private final Map<Integer, ClickHandler> handlers = new HashMap<>();
    private Runnable onClose;

    public ChestMenu(int rows, Component title) {
        this.inventory = Bukkit.createInventory(this, Math.max(1, Math.min(6, rows)) * 9, title);
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    public int size() {
        return inventory.getSize();
    }

    public ChestMenu set(int slot, ItemStack item, ClickHandler handler) {
        if (slot < 0 || slot >= inventory.getSize()) {
            return this;
        }
        inventory.setItem(slot, item);
        if (handler == null) {
            handlers.remove(slot);
        } else {
            handlers.put(slot, handler);
        }
        return this;
    }

    public ChestMenu fill(ItemStack filler) {
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            if (inventory.getItem(slot) == null) {
                inventory.setItem(slot, filler);
            }
        }
        return this;
    }

    public ChestMenu onClose(Runnable onClose) {
        this.onClose = onClose;
        return this;
    }

    void handle(int slot, Player player, org.bukkit.event.inventory.ClickType click) {
        ClickHandler handler = handlers.get(slot);
        if (handler != null) {
            handler.click(player, click);
        }
    }

    void closed() {
        if (onClose != null) {
            onClose.run();
        }
    }

    public void open(Player player) {
        player.openInventory(inventory);
    }
}
