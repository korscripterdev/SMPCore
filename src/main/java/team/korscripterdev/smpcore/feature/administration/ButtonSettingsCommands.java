package team.korscripterdev.smpcore.feature.administration;

import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import team.korscripterdev.smpcore.command.CommandCall;
import team.korscripterdev.smpcore.command.CommandFailure;
import team.korscripterdev.smpcore.command.Suggester;
import team.korscripterdev.smpcore.configuration.Durations;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.interactive.Button;
import team.korscripterdev.smpcore.interactive.ButtonRole;
import team.korscripterdev.smpcore.interactive.DisplayMode;
import team.korscripterdev.smpcore.interactive.InteractiveConfig;
import team.korscripterdev.smpcore.interactive.InteractiveSettings;
import team.korscripterdev.smpcore.lifecycle.ReloadService;
import team.korscripterdev.smpcore.module.SmpModule;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Consumer;

/**
 * /sc interactive: the server-wide chat button settings, changed from a dialog or by command (also from the
 * console). Every change goes through {@link ReloadService#changeConfig}, so an invalid value is refused
 * before anything is saved, comments in config.yml stay, and /sc reload rollback undoes the last change.
 */
final class ButtonSettingsCommands implements Suggester {

    static final String PERMISSION = AdministrationModule.P + "buttons";
    private static final String M = AdministrationModule.ID;
    private static final int WIDTH = 260;

    private static final List<String> GENERAL = List.of("enabled", "hover", "bedrock-fallback", "confirm-important-actions",
            "default-mode", "action-lifetime");
    private static final List<String> GROUPS = keysStartingWith("show.");
    private static final List<String> LOOK;

    static {
        List<String> look = new ArrayList<>(keysStartingWith("colors."));
        look.add("format");
        look.add("separator");
        LOOK = List.copyOf(look);
    }

    private final SMPCore core;
    private final ReloadService reloads;

    ButtonSettingsCommands(SMPCore core, ReloadService reloads) {
        this.core = core;
        this.reloads = reloads;
    }

    private static List<String> keysStartingWith(String prefix) {
        return InteractiveConfig.keys().keySet().stream().filter(k -> k.startsWith(prefix)).toList();
    }

    private InteractiveSettings settings() {
        return core.interactions().settings();
    }

    private Component text(CommandSender viewer, String key, net.kyori.adventure.text.minimessage.tag.resolver.TagResolver... resolvers) {
        return core.messages().render(viewer, key, resolvers);
    }

    // command

    void execute(CommandCall call) throws CommandFailure {
        String action = call.argOr(0, "").toLowerCase(Locale.ROOT);
        switch (action) {
            case "" -> {
                if (call.sender() instanceof Player player) {
                    openMenu(player);
                } else {
                    show(call.sender());
                }
            }
            case "show", "list" -> show(call.sender());
            case "set" -> set(call);
            case "reset" -> {
                if (core.interactions().confirmed(call, M, "admin.buttons.confirm-reset")) {
                    save(call.sender(), "reset", root -> InteractiveConfig.write(root, InteractiveSettings.defaults()));
                }
            }
            default -> throw call.usage();
        }
    }

    private void set(CommandCall call) throws CommandFailure {
        call.requireSize(3);
        String key = call.arg(1).toLowerCase(Locale.ROOT);
        if (InteractiveConfig.kind(key).isEmpty()) {
            throw new CommandFailure("admin.buttons.unknown-key", Placeholder.unparsed("key", key))
                    .followUp(showButton());
        }
        String raw = call.joinFrom(2);
        Object value = InteractiveConfig.parse(key, raw).orElseThrow(() -> new CommandFailure("admin.buttons.invalid-value",
                Placeholder.unparsed("key", key), Placeholder.unparsed("value", raw)));
        save(call.sender(), key, root -> InteractiveConfig.set(root, key, value));
    }

    private Button showButton() {
        return Button.run(ButtonRole.INFO, "interactive.button.view-list", "smpcore", "interactive", "show")
                .permission(PERMISSION).hover("admin.buttons.hover-show");
    }

    /** Every setting with its current value and a button that fills in the command to change it. */
    private void show(CommandSender sender) {
        InteractiveSettings settings = settings();
        core.messages().send(sender, "admin.buttons.header");
        for (String key : InteractiveConfig.keys().keySet()) {
            Component line = text(sender, "admin.buttons.entry", Placeholder.unparsed("key", key),
                    Placeholder.unparsed("value", InteractiveConfig.text(settings, key)));
            core.interactions().sendLine(sender, M, line,
                    Button.suggest(ButtonRole.INFO, "interactive.button.change", "smpcore", "interactive", "set", key)
                            .permission(PERMISSION).hover("admin.buttons.hover-change"));
        }
    }

    /**
     * Saves one change. A refused change lists its problems; a saved one offers to undo it.
     *
     * @return whether the change was saved
     */
    private boolean save(CommandSender sender, String what, Consumer<YamlConfiguration> change) {
        ReloadService.Result result = reloads.changeConfig(sender.getName(), "interactive " + what, change);
        if (!result.applied()) {
            core.messages().send(sender, "admin.buttons.rejected", Placeholder.unparsed("count", String.valueOf(result.problems().size())));
            result.problems().forEach(problem -> core.messages().send(sender, "admin.reload.problem", Placeholder.unparsed("problem", problem)));
            return false;
        }
        core.messages().send(sender, "admin.buttons.saved");
        core.interactions().sendRow(sender, M,
                Button.run(ButtonRole.WARNING, "interactive.button.undo", "smpcore", "reload", "rollback")
                        .permission(AdministrationModule.P + "reload").hover("admin.buttons.hover-undo"),
                showButton().optional());
        return true;
    }

    // dialogs

    private boolean allowed(Player player) {
        if (core.permissions().has(player, PERMISSION)) {
            return true;
        }
        core.messages().send(player, "command.no-permission");
        return false;
    }

    void openMenu(Player player) {
        if (!allowed(player)) {
            return;
        }
        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(pageButton(player, "admin.buttons.page-general", this::openGeneral));
        buttons.add(pageButton(player, "admin.buttons.page-groups", this::openGroups));
        buttons.add(pageButton(player, "admin.buttons.page-look", this::openLook));
        buttons.add(pageButton(player, "admin.buttons.page-modules", this::openModules));
        buttons.add(pageButton(player, "admin.buttons.page-reset", p -> core.dialogs().confirm(p, text(p, "admin.buttons.title"),
                List.of(text(p, "admin.buttons.confirm-reset")), q -> {
                    if (allowed(q) && save(q, "reset", root -> InteractiveConfig.write(root, InteractiveSettings.defaults()))) {
                        openMenu(q);
                    }
                })));
        core.dialogs().showMenu(player, text(player, "admin.buttons.title"), List.of(text(player, "admin.buttons.body")), buttons, 2);
    }

    private ActionButton pageButton(Player player, String key, Consumer<Player> open) {
        return core.dialogs().button(player, text(player, key), text(player, key + "-hover"), p -> {
            if (allowed(p)) {
                open.accept(p);
            }
        });
    }

    private static String input(String key) {
        return key.replace('.', '_').replace('-', '_');
    }

    private Component label(Player player, String key) {
        return text(player, "admin.buttons.field." + key.replace('.', '-'));
    }

    private void openGeneral(Player player) {
        InteractiveSettings s = settings();
        List<DialogInput> inputs = new ArrayList<>();
        for (String key : GENERAL) {
            switch (InteractiveConfig.kind(key).orElseThrow()) {
                case BOOLEAN -> inputs.add(bool(player, key, (Boolean) InteractiveConfig.value(s, key)));
                case MODE -> {
                    List<SingleOptionDialogInput.OptionEntry> modes = new ArrayList<>();
                    for (DisplayMode mode : DisplayMode.values()) {
                        modes.add(SingleOptionDialogInput.OptionEntry.create(mode.id(),
                                text(player, "interactive.mode." + mode.id()), mode == s.defaultMode()));
                    }
                    inputs.add(DialogInput.singleOption(input(key), label(player, key), modes).width(WIDTH).build());
                }
                case DURATION -> {
                    int seconds = Math.round(InteractiveConfig.lifetimeSeconds(s.actionLifetime()) / 10f) * 10;
                    inputs.add(DialogInput.numberRange(input(key), label(player, key), 10f, 3600f)
                            .step(10f).initial((float) Math.max(10, seconds)).width(WIDTH).build());
                }
                default -> throw new IllegalStateException(key);
            }
        }
        form(player, "admin.buttons.page-general", inputs, GENERAL, this::openGeneral);
    }

    private void openGroups(Player player) {
        InteractiveSettings s = settings();
        List<DialogInput> inputs = new ArrayList<>();
        for (String key : GROUPS) {
            inputs.add(bool(player, key, (Boolean) InteractiveConfig.value(s, key)));
        }
        form(player, "admin.buttons.page-groups", inputs, GROUPS, this::openGroups);
    }

    private void openLook(Player player) {
        InteractiveSettings s = settings();
        List<DialogInput> inputs = new ArrayList<>();
        for (String key : LOOK) {
            int max = key.startsWith("colors.") ? 32 : 100;
            inputs.add(DialogInput.text(input(key), label(player, key)).initial(String.valueOf(InteractiveConfig.value(s, key)))
                    .maxLength(max).width(WIDTH).build());
        }
        form(player, "admin.buttons.page-look", inputs, LOOK, this::openLook);
    }

    private DialogInput bool(Player player, String key, boolean initial) {
        return DialogInput.bool(input(key), label(player, key)).initial(initial).build();
    }

    /** The page form; on save the values are written together, or refused together. */
    private void form(Player player, String titleKey, List<DialogInput> inputs, List<String> keys, Consumer<Player> reopen) {
        core.dialogs().form(player, text(player, titleKey), List.of(text(player, titleKey + "-hover")), inputs,
                (view, p) -> {
                    if (!allowed(p)) {
                        return;
                    }
                    Map<String, Object> values = read(view, keys);
                    if (save(p, String.join(",", values.keySet()), root -> values.forEach((k, v) -> InteractiveConfig.set(root, k, v)))) {
                        openMenu(p);
                    } else {
                        reopen.accept(p);
                    }
                }, this::openMenu);
    }

    private static Map<String, Object> read(DialogResponseView view, List<String> keys) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (String key : keys) {
            String id = input(key);
            Object value = switch (InteractiveConfig.kind(key).orElseThrow()) {
                case BOOLEAN -> view.getBoolean(id);
                case DURATION -> {
                    Float seconds = view.getFloat(id);
                    yield seconds == null ? null : Durations.format(Duration.ofSeconds(Math.round(seconds)));
                }
                case STYLE -> {
                    String style = view.getText(id);
                    yield style == null ? null : style.trim();
                }
                default -> view.getText(id);
            };
            if (value != null) {
                values.put(key, value);
            }
        }
        return values;
    }

    /** One switch per module; a module switched off shows commands to type instead of buttons. */
    private void openModules(Player player) {
        InteractiveSettings s = settings();
        List<String> ids = moduleIds();
        List<DialogInput> inputs = new ArrayList<>();
        for (String id : ids) {
            inputs.add(DialogInput.bool(moduleInput(id), text(player, "admin.buttons.field.module", Placeholder.unparsed("module", id)))
                    .initial(!s.disabledModules().contains(id)).build());
        }
        core.dialogs().form(player, text(player, "admin.buttons.page-modules"), List.of(text(player, "admin.buttons.page-modules-hover")),
                inputs, (view, p) -> {
                    if (!allowed(p)) {
                        return;
                    }
                    // Keep entries for modules that are not loaded right now.
                    TreeSet<String> disabled = new TreeSet<>(settings().disabledModules());
                    for (String id : ids) {
                        Boolean on = view.getBoolean(moduleInput(id));
                        if (on != null) {
                            if (on) {
                                disabled.remove(id);
                            } else {
                                disabled.add(id);
                            }
                        }
                    }
                    List<String> value = new ArrayList<>(disabled);
                    if (save(p, "disabled-modules", root -> InteractiveConfig.set(root, "disabled-modules", value))) {
                        openMenu(p);
                    } else {
                        openModules(p);
                    }
                }, this::openMenu);
    }

    private static String moduleInput(String id) {
        return "module_" + id.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
    }

    private List<String> moduleIds() {
        TreeSet<String> ids = new TreeSet<>();
        for (SmpModule module : core.modules().modules()) {
            ids.add(module.id());
        }
        return new ArrayList<>(ids);
    }

    // tab completion

    @Override
    public List<String> suggest(CommandCall call) {
        if (call.size() <= 1) {
            return List.of("show", "set", "reset");
        }
        if (!call.arg(0).equalsIgnoreCase("set")) {
            return List.of();
        }
        if (call.size() == 2) {
            return new ArrayList<>(InteractiveConfig.keys().keySet());
        }
        if (call.size() == 3) {
            return switch (InteractiveConfig.kind(call.arg(1).toLowerCase(Locale.ROOT)).orElse(InteractiveConfig.Kind.TEXT)) {
                case BOOLEAN -> List.of("true", "false");
                case MODE -> List.of("full", "simple", "text");
                case DURATION -> List.of("30s", "1m", "5m", "15m");
                case STYLE -> List.of("green", "red", "aqua", "yellow", "gray", "#55FF55");
                case MODULES -> moduleIds();
                case TEXT -> List.of();
            };
        }
        return List.of();
    }
}
