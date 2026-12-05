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
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.configuration.file.YamlConfiguration;

import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Registers the static pause-screen dialog. Registry dialogs are the same for every player and are opened by
 * the client without asking the server, so the dialog lists the player menu entries known at startup (see
 * {@link EscMenu}) in the server language, plus a button for the full personal menu ({@link #OPEN_MENU}). Each
 * click asks the server, which checks the player's access again. With {@code esc-menu.direct-list: false} the
 * dialog only holds the button for the personal menu.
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
        DialogType type = config.getBoolean("esc-menu.direct-list", true)
                ? list(context, config)
                : DialogType.notice(ActionButton.builder(button).width(200).action(DialogAction.customClick(OPEN_MENU, null)).build());

        context.getLifecycleManager().registerEventHandler(RegistryEvents.DIALOG.compose().newHandler(event ->
                event.registry().register(key, builder -> builder
                        .base(DialogBase.builder(title).canCloseWithEscape(true).pause(false)
                                .afterAction(DialogBase.DialogAfterAction.CLOSE).build())
                        .type(type))));

        context.getLifecycleManager().registerEventHandler(LifecycleEvents.TAGS.postFlatten(RegistryKey.DIALOG), event -> {
            event.registrar().addToTag(DialogTagKeys.PAUSE_SCREEN_ADDITIONS, List.of(key));
            if (quickActions) {
                event.registrar().addToTag(DialogTagKeys.QUICK_ACTIONS, List.of(key));
            }
        });
    }

    /** One button per menu entry of an enabled module, then the full personal menu. */
    private static DialogType list(BootstrapContext context, YamlConfiguration config) {
        Path data = context.getDataDirectory();
        String forced = config.getString("language.forced", "");
        String locale = forced == null || forced.isBlank() ? config.getString("language.default", "en_us") : forced;
        Map<String, String> messages = Map.of();
        try (FileSystem jar = FileSystems.newFileSystem(context.getPluginSource())) {
            messages = EscMenu.messages(data.resolve("languages"), jar.getPath("languages"), locale);
        } catch (Exception e) {
            context.getLogger().warn("Could not read the language files for the pause screen menu: {}", e.getMessage());
        }
        // Menu labels are plain text; the colour tags of the language files have no meaning before the plugin starts.
        MiniMessage mini = MiniMessage.builder().tags(TagResolver.resolver(TagResolver.standard(),
                TagResolver.resolver(Set.of("success", "error", "warn", "info", "accent", "muted", "highlight"),
                        (arguments, ctx) -> Tag.styling(style -> { })))).build();
        List<ActionButton> buttons = new ArrayList<>();
        for (EscMenu.Item item : EscMenu.visible(readConfig(data.resolve("modules.yml")), readConfig(data.resolve("features.yml")))) {
            String label = messages.getOrDefault(item.labelKey(), item.id());
            buttons.add(ActionButton.builder(mini.deserialize(label)).width(150)
                    .action(DialogAction.customClick(EscMenu.clickKey(item), null)).build());
        }
        buttons.add(ActionButton.builder(mini.deserialize(messages.getOrDefault("menu.open-full", "Full menu"))).width(150)
                .action(DialogAction.customClick(OPEN_MENU, null)).build());
        return DialogType.multiAction(buttons).columns(2).build();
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
