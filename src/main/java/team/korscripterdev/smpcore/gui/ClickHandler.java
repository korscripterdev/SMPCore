package team.korscripterdev.smpcore.gui;

import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

@FunctionalInterface
public interface ClickHandler {
    void click(Player player, ClickType click);
}
