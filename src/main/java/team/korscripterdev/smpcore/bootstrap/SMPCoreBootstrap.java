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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Registers the pause-screen dialog slots (see {@link EscMenu}). Each slot holds the menu in the server language;
 * that is what players see only if the per-player rewrite ({@code PauseMenus}) cannot run on this server version.
 * With {@code esc-menu.style: menu} (the default) the dialog is the menu itself: the personal menu entries and the
 * administration button. With {@code button} it holds one button that opens the personal menu ({@link #OPEN_MENU}).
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
        boolean quickActions = config.getBoolean("esc-menu.quick-actions", true);
        TypedKey<Dialog> key = TypedKey.create(RegistryKey.DIALOG, MENU_DIALOG);
        Map<String, String> messages = new HashMap<>();
        int slots = EscMenu.slotCount(readLanguages(context, config, messages));
        Component title = LABELS.deserialize(title(config.getString("esc-menu.title", ""),
                messages.getOrDefault("menu.server-menu", "Server Menu")));
        DialogType type = "button".equalsIgnoreCase(config.getString("esc-menu.style", "menu"))
                ? DialogType.notice(fullMenuButton(config, messages, 200))
                : menu(context, messages, config.getBoolean("esc-menu.admin-button", true));

        context.getLifecycleManager().registerEventHandler(RegistryEvents.DIALOG.compose().newHandler(event -> {
            for (int slot = 0; slot < slots; slot++) {
                event.registry().register(TypedKey.create(RegistryKey.DIALOG, EscMenu.slotKey(slot)), builder -> builder
                        .base(DialogBase.builder(title).canCloseWithEscape(true).pause(false)
                                .afterAction(DialogBase.DialogAfterAction.CLOSE).build())
                        .type(type));
            }
        }));

        context.getLifecycleManager().registerEventHandler(LifecycleEvents.TAGS.postFlatten(RegistryKey.DIALOG), event -> {
            event.registrar().addToTag(DialogTagKeys.PAUSE_SCREEN_ADDITIONS, List.of(key));
            if (quickActions) {
                event.registrar().addToTag(DialogTagKeys.QUICK_ACTIONS, List.of(key));
            }
        });
    }

    /**
     * Fills {@code messages} with text in the server language, read before the plugin's language system exists,
     * and returns how many languages there are.
     */
    private static int readLanguages(BootstrapContext context, YamlConfiguration config, Map<String, String> messages) {
        String forced = config.getString("language.forced", "");
        String locale = forced == null || forced.isBlank() ? config.getString("language.default", "en_us") : forced;
        Path installed = context.getDataDirectory().resolve("languages");
        try (FileSystem jar = FileSystems.newFileSystem(context.getPluginSource())) {
            messages.putAll(EscMenu.messages(installed, jar.getPath("languages"), locale));
            return EscMenu.languages(installed, jar.getPath("languages")).size();
        } catch (Exception e) {
            context.getLogger().warn("Could not read the language files for the pause screen menu: {}", e.getMessage());
            return 0;
        }
    }

    /**
     * The pause screen button text: {@code esc-menu.title} when set, else {@code menu.server-menu} in the language.
     * "Server Menu" was the bundled value before the title was translated, so it counts as not set.
     */
    public static String title(String configured, String translated) {
        if (configured == null || configured.isBlank() || configured.equals("Server Menu")) {
            return translated;
        }
        return configured;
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
        String text = buttonText(config.getString("esc-menu.button", ""), messages.getOrDefault("menu.open-full", "Full menu"));
        return ActionButton.builder(LABELS.deserialize(text)).width(width).action(DialogAction.customClick(OPEN_MENU, null)).build();
    }

    /** {@code esc-menu.button} when set, else the translated text. */
    public static String buttonText(String configured, String translated) {
        if (configured == null || configured.isBlank() || configured.equals("Open")) {
            return translated;
        }
        return configured;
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
        if (buttons.isEmpty()) {
            return DialogType.notice(); // a multi-action dialog needs at least one button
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
