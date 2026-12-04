package team.korscripterdev.smpcore.feature.administration;

import io.papermc.paper.registry.data.dialog.ActionButton;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import team.korscripterdev.smpcore.command.CommandCall;
import team.korscripterdev.smpcore.command.CommandFailure;
import team.korscripterdev.smpcore.command.Suggester;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.interactive.Button;
import team.korscripterdev.smpcore.interactive.ButtonRole;
import team.korscripterdev.smpcore.interactive.DisplayMode;
import team.korscripterdev.smpcore.interactive.Interactions;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * /sc buttons, /sc confirm and /sc cancel: how a player sees chat buttons, and the typed way to answer a
 * confirmation for players who cannot or do not want to click.
 */
final class DisplayCommands implements Suggester {

    private final SMPCore core;

    DisplayCommands(SMPCore core) {
        this.core = core;
    }

    private Interactions interactions() {
        return core.interactions();
    }

    void buttons(CommandCall call) throws CommandFailure {
        Player player = call.player();
        String raw = call.argOr(0, "").toLowerCase(Locale.ROOT);
        if (raw.isEmpty()) {
            show(player);
            return;
        }
        if (raw.equals("reset")) {
            set(player, null);
            return;
        }
        DisplayMode mode = DisplayMode.parse(raw).orElseThrow(call::usage);
        set(player, mode);
    }

    private void set(Player player, DisplayMode mode) {
        interactions().preferences().set(player.getUniqueId(), mode);
        DisplayMode now = interactions().modeOf(player);
        core.messages().send(player, mode == null ? "interactive.mode-reset" : "interactive.mode-changed",
                Placeholder.component("mode", modeName(player, now)));
        if (!core.interactions().settings().enabled()) {
            core.messages().send(player, "interactive.server-off");
        } else if (now != (mode == null ? interactions().settings().defaultMode() : mode)) {
            core.messages().send(player, "interactive.bedrock");
        }
    }

    private Component modeName(Player player, DisplayMode mode) {
        return core.messages().render(player, "interactive.mode." + mode.id());
    }

    /** Current mode with a button for each other mode, and the dialog link. */
    private void show(Player player) {
        DisplayMode current = interactions().modeOf(player);
        core.messages().send(player, "interactive.mode-current", Placeholder.component("mode", modeName(player, current)));
        List<Button> buttons = new ArrayList<>();
        for (DisplayMode mode : DisplayMode.values()) {
            buttons.add(Button.run(ButtonRole.POSITIVE, "interactive.mode." + mode.id(), "smpcore", "buttons", mode.id())
                    .hover("interactive.mode." + mode.id() + "-hover")
                    .enabledIf(mode != current, "interactive.mode-selected"));
        }
        buttons.add(Button.open(ButtonRole.INFO, "interactive.button.settings", this::openDialog).optional());
        buttons.add(Button.run(ButtonRole.WARNING, "interactive.button.server-settings", "smpcore", "interactive")
                .permission(ButtonSettingsCommands.PERMISSION).hover("admin.buttons.body").optional());
        interactions().sendRow(player, "administration", buttons);
    }

    void openDialog(Player player) {
        DisplayMode current = interactions().modeOf(player);
        List<ActionButton> buttons = new ArrayList<>();
        for (DisplayMode mode : DisplayMode.values()) {
            Component label = modeName(player, mode);
            if (mode == current) {
                label = core.messages().render(player, "admin.language.current", Placeholder.component("language", label));
            }
            buttons.add(core.dialogs().button(player, label, core.messages().render(player, "interactive.mode." + mode.id() + "-hover"),
                    p -> set(p, mode)));
        }
        buttons.add(core.dialogs().button(player, core.messages().render(player, "interactive.mode.default"), Component.empty(),
                p -> set(p, null)));
        core.dialogs().showMenu(player, core.messages().render(player, "interactive.dialog-title"),
                List.of(core.messages().render(player, "interactive.dialog-body")), buttons, 1);
    }

    void confirm(CommandCall call) throws CommandFailure {
        if (!interactions().confirmLatest(call.player())) {
            throw new CommandFailure("interactive.nothing-to-confirm");
        }
    }

    void cancel(CommandCall call) throws CommandFailure {
        if (!interactions().cancelLatest(call.player())) {
            throw new CommandFailure("interactive.nothing-to-confirm");
        }
        call.reply("interactive.cancelled");
    }

    @Override
    public List<String> suggest(CommandCall call) {
        if (call.size() <= 1) {
            List<String> options = new ArrayList<>();
            for (DisplayMode mode : DisplayMode.values()) {
                options.add(mode.id());
            }
            options.add("reset");
            return options;
        }
        return List.of();
    }
}
