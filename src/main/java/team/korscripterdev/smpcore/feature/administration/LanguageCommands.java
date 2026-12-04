package team.korscripterdev.smpcore.feature.administration;

import io.papermc.paper.registry.data.dialog.ActionButton;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import team.korscripterdev.smpcore.audit.LogCategory;
import team.korscripterdev.smpcore.command.CommandCall;
import team.korscripterdev.smpcore.command.CommandFailure;
import team.korscripterdev.smpcore.command.Suggester;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.localization.Locales;
import team.korscripterdev.smpcore.player.KnownPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

final class LanguageCommands implements Suggester {

    private static final String OTHERS = AdministrationModule.P + "language.others";

    private final SMPCore core;

    LanguageCommands(SMPCore core) {
        this.core = core;
    }

    void execute(CommandCall call) throws CommandFailure {
        String action = call.argOr(0, "").toLowerCase(Locale.ROOT);
        switch (action) {
            case "" -> {
                if (call.sender() instanceof Player player) {
                    openDialog(player);
                } else {
                    list(call);
                }
            }
            case "list", "ls" -> list(call);
            case "set", "s" -> {
                call.requireSize(2);
                String locale = Locales.resolve(call.arg(1), core.messages().availableLocales())
                        .orElseThrow(() -> new CommandFailure("admin.language.unknown", Placeholder.unparsed("language", call.arg(1))));
                UUID target = target(call, 2);
                apply(call, target, locale);
            }
            case "reset", "r" -> apply(call, target(call, 1), "");
            default -> throw call.usage();
        }
    }

    private UUID target(CommandCall call, int index) throws CommandFailure {
        if (call.size() > index) {
            call.require(OTHERS);
            KnownPlayer known = call.known(index);
            return known.uuid();
        }
        return call.player().getUniqueId();
    }

    private void apply(CommandCall call, UUID target, String locale) {
        core.players().setLocale(target, locale);
        String name = core.players().nameOf(target);
        if (call.sender() instanceof Player player && player.getUniqueId().equals(target)) {
            call.reply(locale.isEmpty() ? "admin.language.reset" : "admin.language.changed", Placeholder.unparsed("language", locale));
        } else {
            call.reply(locale.isEmpty() ? "admin.language.reset-other" : "admin.language.changed-other",
                    Placeholder.unparsed("language", locale), Placeholder.unparsed("player", name));
            core.audit().log(LogCategory.SETTINGS, call.sender().getName(), "language " + name, locale.isEmpty() ? "auto" : locale);
        }
    }

    private void list(CommandCall call) {
        call.reply("admin.language.list", Placeholder.unparsed("languages", String.join(", ", core.messages().availableLocales())));
    }

    void openDialog(Player player) {
        List<ActionButton> buttons = new ArrayList<>();
        String current = core.messages().chosenLocale(player.getUniqueId());
        buttons.add(core.dialogs().button(player, core.messages().render(player, "admin.language.auto"),
                Component.empty(), p -> {
                    core.players().setLocale(p.getUniqueId(), "");
                    core.messages().send(p, "admin.language.reset");
                }));
        for (String locale : core.messages().availableLocales()) {
            String name = core.messages().raw(locale, "language.name");
            Component label = Component.text(name == null ? locale : name + " (" + locale + ")");
            if (locale.equals(current)) {
                label = core.messages().render(player, "admin.language.current", Placeholder.component("language", label));
            }
            buttons.add(core.dialogs().button(player, label, Component.empty(), p -> {
                core.players().setLocale(p.getUniqueId(), locale);
                core.messages().send(p, "admin.language.changed", Placeholder.unparsed("language", locale));
            }));
        }
        core.dialogs().showMenu(player, core.messages().render(player, "admin.menu.language"), List.of(), buttons, 3);
    }

    @Override
    public List<String> suggest(CommandCall call) {
        if (call.size() <= 1) {
            return List.of("list", "set", "reset");
        }
        String action = call.arg(0).toLowerCase(Locale.ROOT);
        if (call.size() == 2 && (action.equals("set") || action.equals("s"))) {
            return core.messages().availableLocales();
        }
        if (call.has(OTHERS) && ((call.size() == 3 && action.startsWith("s")) || (call.size() == 2 && action.startsWith("r")))) {
            return List.copyOf(core.players().names());
        }
        return List.of();
    }
}
