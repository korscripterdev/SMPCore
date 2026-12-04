package team.korscripterdev.smpcore.bootstrap;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.plugin.bootstrap.BootstrapContext;
import io.papermc.paper.plugin.bootstrap.PluginBootstrap;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import io.papermc.paper.registry.RegistryKey;
import io.papermc.paper.registry.TypedKey;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import io.papermc.paper.registry.event.RegistryEvents;
import io.papermc.paper.registry.keys.tags.DialogTagKeys;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.configuration.file.YamlConfiguration;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Registers the static pause-screen dialog. Registry dialogs cannot depend on the viewer, so this one only
 * holds a button that asks the server to open the per-player menu (see {@link #OPEN_MENU}).
 */
public final class SMPCoreBootstrap implements PluginBootstrap {

    public static final Key MENU_DIALOG = Key.key("smpcore", "menu");
    public static final Key OPEN_MENU = Key.key("smpcore", "open_menu");

    @Override
    public void bootstrap(BootstrapContext context) {
        YamlConfiguration config = readConfig(context.getDataDirectory().resolve("config.yml"));
        if (!config.getBoolean("esc-menu.enabled", true)) {
            return;
        }
        MiniMessage mini = MiniMessage.miniMessage();
        Component title = mini.deserialize(config.getString("esc-menu.title", "Server Menu"));
        Component button = mini.deserialize(config.getString("esc-menu.button", "Open"));
        boolean quickActions = config.getBoolean("esc-menu.quick-actions", true);
        TypedKey<Dialog> key = TypedKey.create(RegistryKey.DIALOG, MENU_DIALOG);

        context.getLifecycleManager().registerEventHandler(RegistryEvents.DIALOG.compose().newHandler(event ->
                event.registry().register(key, builder -> builder
                        .base(DialogBase.builder(title).canCloseWithEscape(true).pause(false)
                                .afterAction(DialogBase.DialogAfterAction.CLOSE).build())
                        .type(DialogType.notice(ActionButton.builder(button).width(200)
                                .action(DialogAction.customClick(OPEN_MENU, null)).build())))));

        context.getLifecycleManager().registerEventHandler(LifecycleEvents.TAGS.postFlatten(RegistryKey.DIALOG), event -> {
            event.registrar().addToTag(DialogTagKeys.PAUSE_SCREEN_ADDITIONS, List.of(key));
            if (quickActions) {
                event.registrar().addToTag(DialogTagKeys.QUICK_ACTIONS, List.of(key));
            }
        });
    }

    private static YamlConfiguration readConfig(Path file) {
        YamlConfiguration yaml = new YamlConfiguration();
        if (Files.isRegularFile(file)) {
            try {
                yaml.loadFromString(Files.readString(file));
            } catch (Exception ignored) {
                // defaults apply; the plugin reports the broken file during enable
            }
        }
        return yaml;
    }
}
