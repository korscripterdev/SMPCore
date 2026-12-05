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
 * Registers the static pause-screen dialog. With {@code esc-menu.style: menu} (the default) the dialog is the menu
 * itself: the personal menu entries (see {@link EscMenu}) and the administration button, labelled in the server
 * language. Registry dialogs are the same for every player, so each click asks the server, which checks the
 * player's access before opening anything. With {@code button} the dialog holds one button that opens the
 * personal menu ({@link #OPEN_MENU}).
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
        boolean quickActions = config.getBoolean("esc-menu.quick-actions", true);
        TypedKey<Dialog> key = TypedKey.create(RegistryKey.DIALOG, MENU_DIALOG);
        Map<String, String> messages = messages(context, config);
        DialogType type = "button".equalsIgnoreCase(config.getString("esc-menu.style", "menu"))
                ? DialogType.notice(fullMenuButton(config, messages, 200))
                : menu(context, messages, config.getBoolean("esc-menu.admin-button", true));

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

    /** Message text in the server language, read before the plugin's language system exists. */
    private static Map<String, String> messages(BootstrapContext context, YamlConfiguration config) {
        String forced = config.getString("language.forced", "");
        String locale = forced == null || forced.isBlank() ? config.getString("language.default", "en_us") : forced;
        try (FileSystem jar = FileSystems.newFileSystem(context.getPluginSource())) {
            return EscMenu.messages(context.getDataDirectory().resolve("languages"), jar.getPath("languages"), locale);
        } catch (Exception e) {
            context.getLogger().warn("Could not read the language files for the pause screen menu: {}", e.getMessage());
            return Map.of();
        }
    }

    // Labels are plain text; the colour tags of the language files have no meaning before the plugin starts.
    private static final MiniMessage LABELS = MiniMessage.builder().tags(TagResolver.resolver(TagResolver.standard(),
            TagResolver.resolver(Set.of("success", "error", "warn", "info", "accent", "muted", "highlight"),
                    (arguments, ctx) -> Tag.styling(style -> { })))).build();

    /**
     * The button that opens the full personal menu. "Open" was the bundled text before the full menu button got
     * its own translated name, so it is treated like an empty value.
     */
    private static ActionButton fullMenuButton(YamlConfiguration config, Map<String, String> messages, int width) {
        String text = config.getString("esc-menu.button", "");
        if (text == null || text.isBlank() || text.equals("Open")) {
            text = messages.getOrDefault("menu.open-full", "Full menu");
        }
        return ActionButton.builder(LABELS.deserialize(text)).width(width).action(DialogAction.customClick(OPEN_MENU, null)).build();
    }

    /** The menu itself: one button per entry of an enabled module, then Administration. */
    private static DialogType menu(BootstrapContext context, Map<String, String> messages, boolean adminButton) {
        Path data = context.getDataDirectory();
        List<EscMenu.Item> items = new ArrayList<>(EscMenu.visible(readConfig(data.resolve("modules.yml")),
                readConfig(data.resolve("features.yml"))));
        if (adminButton) {
            items.add(EscMenu.ADMIN);
        }
        List<ActionButton> buttons = new ArrayList<>();
        for (EscMenu.Item item : items) {
            String label = messages.getOrDefault(item.labelKey(), item.id());
            buttons.add(ActionButton.builder(LABELS.deserialize(label)).width(150)
                    .action(DialogAction.customClick(EscMenu.clickKey(item), null)).build());
        }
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
