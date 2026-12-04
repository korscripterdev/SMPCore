package team.korscripterdev.smpcore.feature.administration;

import io.papermc.paper.registry.data.dialog.ActionButton;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import team.korscripterdev.smpcore.audit.LogCategory;
import team.korscripterdev.smpcore.command.CommandCall;
import team.korscripterdev.smpcore.command.CommandFailure;
import team.korscripterdev.smpcore.command.Suggester;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.interactive.Button;
import team.korscripterdev.smpcore.interactive.ButtonGroup;
import team.korscripterdev.smpcore.interactive.ButtonRole;
import team.korscripterdev.smpcore.module.ModuleManager;
import team.korscripterdev.smpcore.module.SmpModule;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class ModuleCommands implements Suggester {

    private static final String M = AdministrationModule.ID;

    private static final String TOGGLE = AdministrationModule.P + "modules.toggle";

    private final SMPCore core;

    ModuleCommands(SMPCore core) {
        this.core = core;
    }

    void execute(CommandCall call) throws CommandFailure {
        String action = call.argOr(0, "list").toLowerCase(Locale.ROOT);
        switch (action) {
            case "list", "ls" -> list(call.sender());
            case "info", "i" -> info(call, module(call));
            case "enable", "on" -> {
                call.require(TOGGLE);
                toggle(call.sender(), module(call), true);
            }
            case "disable", "off" -> {
                call.require(TOGGLE);
                SmpModule module = module(call);
                if (core.interactions().confirmed(call, M, "admin.module.confirm-disable", Placeholder.unparsed("module", module.id()))) {
                    toggle(call.sender(), module, false);
                }
            }
            default -> throw call.usage();
        }
    }

    private SmpModule module(CommandCall call) throws CommandFailure {
        call.requireSize(2);
        SmpModule module = core.modules().module(call.arg(1).toLowerCase(Locale.ROOT));
        if (module == null) {
            throw new CommandFailure("admin.module.unknown", Placeholder.unparsed("module", call.arg(1)));
        }
        return module;
    }

    private void list(CommandSender sender) {
        core.messages().send(sender, "admin.module.header");
        for (SmpModule module : core.modules().modules()) {
            core.interactions().sendLine(sender, M, core.messages().render(sender, "admin.module.entry",
                            Placeholder.unparsed("module", module.id()),
                            Placeholder.component("state", state(sender, module.id())),
                            Placeholder.unparsed("features", String.valueOf(core.features().byModule(module.id()).size()))),
                    Button.run(ButtonRole.INFO, "interactive.button.details", "smpcore", "modules", "info", module.id())
                            .group(ButtonGroup.DETAILS).hover("interactive.hover-details").optional(),
                    toggleButton(module));
        }
        if (sender instanceof Player) {
            core.interactions().sendRow(sender, M, Button.open(ButtonRole.INFO, "interactive.button.open-menu", this::openDialog)
                    .group(ButtonGroup.GUI_LINKS).permission(AdministrationModule.P + "modules").hover("interactive.hover-open-menu")
                    .typed("smpcore", "modules").optional());
        }
    }

    /** Enable or disable, for viewers who may toggle modules; it only acts if the module is still in that state. */
    private Button toggleButton(SmpModule module) {
        boolean enabled = core.modules().isEnabled(module.id());
        return Button.run(enabled ? ButtonRole.NEGATIVE : ButtonRole.POSITIVE,
                        enabled ? "interactive.button.disable" : "interactive.button.enable",
                        "smpcore", "modules", enabled ? "disable" : "enable", module.id())
                .permission(TOGGLE).showIf(!module.required()).hover(enabled ? "interactive.hover-disable" : "interactive.hover-enable")
                .guard(p -> core.modules().isEnabled(module.id()) == enabled);
    }

    private Component state(CommandSender viewer, String id) {
        ModuleManager.State state = core.modules().state(id);
        return core.messages().render(viewer, "admin.module.state." + state.name().toLowerCase(Locale.ROOT));
    }

    private void info(CommandCall call, SmpModule module) {
        String failure = core.modules().failure(module.id());
        call.reply("admin.module.info",
                Placeholder.unparsed("module", module.id()),
                Placeholder.component("state", state(call.sender(), module.id())),
                Placeholder.unparsed("dependencies", module.dependencies().isEmpty() ? "-" : String.join(", ", module.dependencies())),
                Placeholder.unparsed("features", String.valueOf(core.features().byModule(module.id()).size())),
                Placeholder.unparsed("reason", failure == null ? "-" : failure));
        core.interactions().sendRow(call.sender(), M, toggleButton(module),
                Button.run(ButtonRole.INFO, "interactive.button.view-list", "smpcore", "features", "list", module.id())
                        .group(ButtonGroup.DETAILS).hover("admin.feature.hover-module", Placeholder.unparsed("module", module.id())));
    }

    boolean toggle(CommandSender sender, SmpModule module, boolean enable) {
        if (module.required() && !enable) {
            core.messages().send(sender, "admin.module.required", Placeholder.unparsed("module", module.id()));
            return false;
        }
        try {
            core.modules().persistState(module.id(), enable);
        } catch (Exception e) {
            core.logger().warning("Could not save modules.yml: " + e.getMessage());
        }
        if (enable) {
            if (core.modules().enable(module.id())) {
                core.messages().send(sender, "admin.module.enabled", Placeholder.unparsed("module", module.id()));
            } else {
                core.messages().send(sender, "admin.module.failed", Placeholder.unparsed("module", module.id()),
                        Placeholder.unparsed("reason", String.valueOf(core.modules().failure(module.id()))));
            }
        } else {
            List<String> disabled = core.modules().disable(module.id());
            core.messages().send(sender, "admin.module.disabled",
                    Placeholder.unparsed("modules", disabled.isEmpty() ? module.id() : String.join(", ", disabled)));
        }
        core.audit().log(LogCategory.ADMINISTRATION, sender.getName(), (enable ? "enable" : "disable") + " module " + module.id(), "");
        core.commands().refreshClients();
        return true;
    }

    void openDialog(Player player) {
        List<ActionButton> buttons = new ArrayList<>();
        boolean canToggle = core.permissions().has(player, TOGGLE);
        for (SmpModule module : core.modules().modules()) {
            boolean enabled = core.modules().isEnabled(module.id());
            Component label = core.messages().render(player, "admin.module.button",
                    Placeholder.unparsed("module", module.id()), Placeholder.component("state", state(player, module.id())));
            Component tooltip = core.messages().render(player, canToggle && !module.required()
                    ? (enabled ? "admin.module.click-disable" : "admin.module.click-enable") : "admin.module.click-none");
            buttons.add(core.dialogs().button(player, label, tooltip, p -> {
                if (!module.required() && core.permissions().has(p, TOGGLE)) {
                    toggle(p, module, !core.modules().isEnabled(module.id()));
                }
                openDialog(p);
            }));
        }
        core.dialogs().showMenu(player, core.messages().render(player, "admin.menu.modules"), List.of(), buttons, 2);
    }

    @Override
    public List<String> suggest(CommandCall call) {
        if (call.size() <= 1) {
            return List.of("list", "info", "enable", "disable");
        }
        if (call.size() == 2) {
            return core.modules().modules().stream().map(SmpModule::id).toList();
        }
        return List.of();
    }
}
