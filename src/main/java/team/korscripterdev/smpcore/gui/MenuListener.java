package team.korscripterdev.smpcore.gui;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cancels every interaction with SMPCore menus and forwards clicks inside the top inventory.
 * Clicks are rate limited per player to stop macro double-clicks from repeating purchases or teleports.
 */
public final class MenuListener implements Listener {

    private static final long MIN_CLICK_INTERVAL_MS = 150;

    private final Map<UUID, Long> lastClick = new ConcurrentHashMap<>();

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder(false) instanceof ChestMenu menu)) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        if (event.getClickedInventory() != event.getView().getTopInventory()) {
            return;
        }
        long now = System.currentTimeMillis();
        Long previous = lastClick.put(player.getUniqueId(), now);
        if (previous != null && now - previous < MIN_CLICK_INTERVAL_MS) {
            return;
        }
        menu.handle(event.getRawSlot(), player, event.getClick());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder(false) instanceof ChestMenu) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (event.getInventory().getHolder(false) instanceof ChestMenu menu) {
            menu.closed();
        }
        lastClick.remove(event.getPlayer().getUniqueId());
    }
}
