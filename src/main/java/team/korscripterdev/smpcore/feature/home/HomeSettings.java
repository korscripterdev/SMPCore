package team.korscripterdev.smpcore.feature.home;

import org.bukkit.Material;
import team.korscripterdev.smpcore.configuration.SettingsReader;
import team.korscripterdev.smpcore.gui.Items;

import java.util.List;
import java.util.Locale;
import java.util.Set;

record HomeSettings(int defaultLimit, String defaultName, Set<String> disabledWorlds, Material defaultIcon) {

    static HomeSettings read(SettingsReader r) {
        return new HomeSettings(
                r.integer("default-limit", 3, 0, 1000),
                r.string("default-name", "home").toLowerCase(Locale.ROOT),
                Set.copyOf(r.strings("disabled-worlds", List.of())),
                Items.material(r.string("default-icon", "RED_BED"), Material.RED_BED));
    }
}
