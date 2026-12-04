package team.korscripterdev.smpcore.interactive;

import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import team.korscripterdev.smpcore.command.CommandCall;
import team.korscripterdev.smpcore.command.CommandRegistry;
import team.korscripterdev.smpcore.command.CommandSpec;
import team.korscripterdev.smpcore.localization.Messages;
import team.korscripterdev.smpcore.permission.PermissionService;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.function.IntFunction;

/**
 * Turns {@link Button}s into chat components for one viewer, and runs them when clicked.
 *
 * <p>A click is never trusted. Command buttons run through {@link CommandRegistry#execute}, which checks the
 * command, module, feature, permission, world, cooldown and combat state again. Guarded and one-time buttons are
 * server-side callbacks that check their guard first. Values that could break a command string are never written
 * into one. Console, players in text mode and Bedrock players see the command to type instead of a button.
 */
public final class Interactions {

    private final JavaPlugin plugin;
    private final Messages messages;
    private final CommandRegistry commands;
    private final PermissionService permissions;
    private final DisplayPreferences preferences;
    private final PendingActions pending = new PendingActions(System::currentTimeMillis);
    private final ThreadLocal<Boolean> confirming = ThreadLocal.withInitial(() -> false);
    private volatile InteractiveSettings settings = InteractiveSettings.defaults();

    public Interactions(JavaPlugin plugin, Messages messages, CommandRegistry commands, PermissionService permissions,
                        DisplayPreferences preferences) {
        this.plugin = plugin;
        this.messages = messages;
        this.commands = commands;
        this.permissions = permissions;
        this.preferences = preferences;
    }

    public void apply(InteractiveSettings settings) {
        this.settings = settings;
    }

    public InteractiveSettings settings() {
        return settings;
    }

    public DisplayPreferences preferences() {
        return preferences;
    }

    /** Floodgate gives Bedrock players a UUID whose upper half is zero. */
    public static boolean isBedrock(UUID uuid) {
        return uuid.getMostSignificantBits() == 0;
    }

    public DisplayMode modeOf(CommandSender viewer) {
        if (!(viewer instanceof Player player) || !settings.enabled()) {
            return DisplayMode.TEXT;
        }
        if (settings.bedrockFallback() && isBedrock(player.getUniqueId())) {
            return DisplayMode.TEXT;
        }
        return preferences.get(player.getUniqueId()).orElse(settings.defaultMode());
    }

    private DisplayMode modeOf(CommandSender viewer, String module) {
        return module != null && settings.disabledModules().contains(module.toLowerCase(Locale.ROOT)) ? DisplayMode.TEXT : modeOf(viewer);
    }

    // rendering

    /** The button for this viewer, or empty when they should not see it. */
    public Optional<Component> button(CommandSender viewer, String module, Button button) {
        return render(viewer, module, button, null);
    }

    /**
     * Makes existing text act like the button, for example a command name in a help list. The text is returned
     * unchanged when the viewer should not get a button.
     */
    public Component link(CommandSender viewer, String module, Component text, Button button) {
        return render(viewer, module, button, text).orElse(text);
    }

    private Optional<Component> render(CommandSender viewer, String module, Button button, Component face) {
        if (!button.visible || !settings.shows(button.group)) {
            return Optional.empty();
        }
        if (!button.permission.isEmpty() && !permissions.has(viewer, button.permission)) {
            return Optional.empty();
        }
        CommandSpec spec = null;
        if (button.kind == Button.Kind.RUN || button.kind == Button.Kind.SUGGEST) {
            spec = commands.spec(button.commandId);
            if (spec == null || !commands.canSee(viewer, spec)) {
                return Optional.empty();
            }
        }
        DisplayMode mode = modeOf(viewer, module);
        if (mode == DisplayMode.SIMPLE && button.optional) {
            return Optional.empty();
        }
        String typed = typedCommand(viewer, button);
        if (mode == DisplayMode.TEXT) {
            if (face != null) {
                return Optional.empty();
            }
            Component label = messages.render(viewer, button.labelKey, button.labelResolvers);
            if (button.kind == Button.Kind.COPY) {
                return Optional.of(messages.render(viewer, "interactive.typed",
                        Placeholder.component("label", label), Placeholder.unparsed("command", button.text)));
            }
            if (typed == null || !button.enabled) {
                return Optional.empty();
            }
            return Optional.of(messages.render(viewer, "interactive.typed",
                    Placeholder.component("label", label), Placeholder.unparsed("command", typed)));
        }
        Component shown = face;
        if (shown == null) {
            ButtonRole role = button.enabled ? button.role : ButtonRole.DISABLED;
            Component label = messages.render(viewer, button.labelKey, button.labelResolvers);
            shown = messages.deserialize(settings.format(), Placeholder.component("label", label))
                    .applyFallbackStyle(Messages.parseStyle(settings.styles().get(role)));
        }
        if (!button.enabled) {
            if (settings.hover() && mode == DisplayMode.FULL && button.disabledKey != null) {
                shown = shown.hoverEvent(HoverEvent.showText(messages.render(viewer, button.disabledKey)));
            }
            return Optional.of(shown);
        }
        if (settings.hover() && mode == DisplayMode.FULL) {
            Component hover = hoverText(viewer, button, typed);
            if (hover != null) {
                shown = shown.hoverEvent(HoverEvent.showText(hover));
            }
        }
        return Optional.of(shown.clickEvent(click(button, spec, viewer)));
    }

    private Component hoverText(CommandSender viewer, Button button, String typed) {
        Component hover = null;
        if (button.hoverKey != null) {
            hover = messages.render(viewer, button.hoverKey, button.hoverResolvers);
        } else if (button.commandId != null) {
            // Without its own hover text a command button explains itself with the command's feature description.
            CommandSpec spec = commands.spec(button.commandId);
            if (spec != null && !spec.feature().isEmpty() && messages.has("feature." + spec.feature())) {
                hover = messages.render(viewer, "feature." + spec.feature());
            }
        }
        if (typed != null && button.kind != Button.Kind.SUGGEST) {
            Component line = messages.render(viewer, "interactive.hover-command", Placeholder.unparsed("command", typed));
            hover = hover == null ? line : hover.append(Component.newline()).append(line);
        }
        return hover;
    }

    private String typedCommand(CommandSender viewer, Button button) {
        String id = button.typedCommandId();
        if (id == null) {
            return null;
        }
        CommandSpec spec = commands.spec(id);
        if (spec == null || !commands.canSee(viewer, spec)) {
            return null;
        }
        String[] args = button.typedArguments();
        return "/" + label(spec) + (args.length == 0 ? "" : " " + String.join(" ", args));
    }

    private String label(CommandSpec spec) {
        return commands.settings(spec.id()).name();
    }

    private ClickEvent<?> click(Button button, CommandSpec spec, CommandSender viewer) {
        switch (button.kind) {
            case COPY -> {
                return ClickEvent.copyToClipboard(button.text);
            }
            case SUGGEST -> {
                String[] args = ClickSafe.arguments(button.args) ? button.args : new String[0];
                return ClickEvent.suggestCommand("/" + label(spec) + " " + (args.length == 0 ? "" : String.join(" ", args) + " "));
            }
            case RUN -> {
                if (!button.needsCallback()) {
                    return ClickEvent.runCommand("/" + label(spec) + (button.args.length == 0 ? "" : " " + String.join(" ", button.args)));
                }
            }
            default -> {
            }
        }
        UUID owner = viewer instanceof Player player ? player.getUniqueId() : null;
        Duration lifetime = button.lifetime != null ? button.lifetime
                : (button.once || button.guard != null ? settings.actionLifetime() : ClickCallback.DEFAULT_LIFETIME);
        ClickCallback.Options options = ClickCallback.Options.builder()
                .uses(button.once ? 1 : ClickCallback.UNLIMITED_USES)
                .lifetime(lifetime)
                .build();
        return ClickEvent.callback((Audience audience) -> {
            if (audience instanceof Player player && player.getUniqueId().equals(owner)) {
                sync(() -> runClicked(player, button));
            }
        }, options);
    }

    /** Main thread. Everything here is checked again because the click may be old. */
    private void runClicked(Player player, Button button) {
        if (!player.isOnline()) {
            return;
        }
        if (!button.permission.isEmpty() && !permissions.has(player, button.permission)) {
            messages.send(player, "command.no-permission");
            return;
        }
        if (button.guard != null && !button.guard.test(player)) {
            messages.send(player, "interactive.expired");
            return;
        }
        if (button.kind == Button.Kind.CALLBACK) {
            button.callback.accept(player);
            return;
        }
        CommandSpec spec = commands.spec(button.commandId);
        if (spec == null) {
            messages.send(player, "command.disabled");
            return;
        }
        commands.execute(spec, player, label(spec), button.args.clone());
    }

    private void sync(Runnable task) {
        if (Bukkit.isPrimaryThread()) {
            task.run();
        } else if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, task);
        }
    }

    /** The buttons this viewer may see, joined by the separator; empty when none. */
    public Component row(CommandSender viewer, String module, List<Button> buttons) {
        List<Component> shown = new ArrayList<>();
        for (Button button : buttons) {
            button(viewer, module, button).ifPresent(shown::add);
        }
        if (shown.isEmpty()) {
            return Component.empty();
        }
        return Component.join(JoinConfiguration.separator(messages.deserialize(settings.separator())), shown);
    }

    public Component row(CommandSender viewer, String module, Button... buttons) {
        return row(viewer, module, List.of(buttons));
    }

    /** Sends the row on its own line if at least one button is visible. */
    public void sendRow(CommandSender viewer, String module, List<Button> buttons) {
        Component row = row(viewer, module, buttons);
        if (!Component.empty().equals(row)) {
            viewer.sendMessage(row);
        }
    }

    public void sendRow(CommandSender viewer, String module, Button... buttons) {
        sendRow(viewer, module, List.of(buttons));
    }

    /** One line of a list: the text, then its buttons on the same line. */
    public void sendLine(CommandSender viewer, String module, Component text, Button... buttons) {
        Component row = row(viewer, module, buttons);
        viewer.sendMessage(Component.empty().equals(row) ? text : text.append(Component.space()).append(row));
    }

    /** Sends a message, then its buttons on the next line. */
    public void send(CommandSender viewer, String module, String key, TagResolver[] resolvers, Button... buttons) {
        messages.send(viewer, key, resolvers);
        sendRow(viewer, module, buttons);
    }

    // pagination

    /**
     * Sends the page line of a list: first, previous, the position, next, last, then any extra buttons such as
     * search or a menu link. {@code argsForPage} builds the command arguments for a page number and must carry any
     * search term or sort order, so they stay the same when the player changes page.
     */
    public void sendPageBar(CommandSender viewer, String module, PageView view, String commandId,
                            IntFunction<String[]> argsForPage, String query, Button... extras) {
        List<Component> parts = new ArrayList<>();
        boolean arrows = view.pages() > 1 || view.hasPrevious();
        if (arrows) {
            nav(viewer, module, parts, "interactive.button.first", view.hasPrevious(), commandId, argsForPage.apply(1), true);
            nav(viewer, module, parts, "interactive.button.previous", view.hasPrevious(), commandId, argsForPage.apply(view.page() - 1), false);
        }
        parts.add(position(viewer, view, query));
        if (arrows) {
            nav(viewer, module, parts, "interactive.button.next", view.hasNext(), commandId, argsForPage.apply(view.page() + 1), false);
            if (view.known()) {
                nav(viewer, module, parts, "interactive.button.last", view.hasNext(), commandId, argsForPage.apply(view.pages()), true);
            }
        }
        for (Button extra : extras) {
            button(viewer, module, extra.groupSet ? extra : extra.group(ButtonGroup.PAGINATION)).ifPresent(parts::add);
        }
        viewer.sendMessage(Component.join(JoinConfiguration.separator(Component.space()), parts));
    }

    private void nav(CommandSender viewer, String module, List<Component> parts, String labelKey, boolean enabled,
                     String commandId, String[] args, boolean optional) {
        Button button = Button.run(ButtonRole.INFO, labelKey, commandId, args)
                .group(ButtonGroup.PAGINATION)
                .hover(labelKey + "-hover")
                .enabledIf(enabled, "interactive.unavailable");
        if (optional) {
            button.optional();
        }
        button(viewer, module, button).ifPresent(parts::add);
    }

    private Component position(CommandSender viewer, PageView view, String query) {
        Component position = view.known()
                ? messages.render(viewer, "interactive.page", Placeholder.unparsed("page", String.valueOf(view.page())),
                Placeholder.unparsed("pages", String.valueOf(view.pages())), Placeholder.unparsed("total", String.valueOf(view.total())))
                : messages.render(viewer, "interactive.page-open", Placeholder.unparsed("page", String.valueOf(view.page())));
        if (query != null && !query.isBlank()) {
            position = position.append(Component.space())
                    .append(messages.render(viewer, "interactive.page-search", Placeholder.unparsed("query", query)));
        }
        return position;
    }

    // confirmations

    /**
     * Asks a player to confirm before an important command goes ahead. Returns true when the command should run
     * now: the sender is not a player, confirmations are off, or this is the confirmed second run. Otherwise it
     * sends the prompt and returns false; confirming runs the whole command again, with every check.
     */
    public boolean confirmed(CommandCall call, String module, String promptKey, TagResolver... resolvers) {
        if (!(call.sender() instanceof Player player) || !settings.confirmations() || confirming.get() || call.origin() == null) {
            return true;
        }
        CommandCall.Origin origin = call.origin();
        confirm(player, module, promptKey, resolvers, () -> {
            confirming.set(true);
            try {
                commands.execute(origin.spec(), player, origin.label(), origin.args());
            } finally {
                confirming.set(false);
            }
        });
        return false;
    }

    /**
     * Asks the player to confirm, then runs {@code action} at most once on the main thread. With confirmations
     * turned off in the config the action runs straight away. The action should check its target again, since
     * things may have changed while the prompt was open.
     */
    public void confirm(Player player, String module, String promptKey, TagResolver[] resolvers, Runnable action) {
        if (!settings.confirmations()) {
            action.run();
            return;
        }
        UUID uuid = player.getUniqueId();
        long token = pending.put(uuid, settings.actionLifetime().toMillis(), action);
        messages.send(player, promptKey, resolvers);
        sendRow(player, module,
                Button.open(ButtonRole.POSITIVE, "interactive.button.confirm", p -> pending.consume(uuid, token)
                                .ifPresentOrElse(Runnable::run, () -> messages.send(p, "interactive.expired")))
                        .once().typed("smpcore", "confirm").hover("interactive.button.confirm-hover"),
                Button.open(ButtonRole.NEGATIVE, "interactive.button.cancel", p -> {
                            if (pending.consume(uuid, token).isPresent()) {
                                messages.send(p, "interactive.cancelled");
                            }
                        })
                        .once().typed("smpcore", "cancel").hover("interactive.button.cancel-hover"));
    }

    /** The typed /smpcore confirm: runs the player's latest unexpired confirmation. */
    public boolean confirmLatest(Player player) {
        Optional<Runnable> action = pending.consumeLatest(player.getUniqueId());
        action.ifPresent(Runnable::run);
        return action.isPresent();
    }

    public boolean cancelLatest(Player player) {
        return pending.cancel(player.getUniqueId());
    }

    public void forget(UUID player) {
        pending.cancel(player);
    }
}
