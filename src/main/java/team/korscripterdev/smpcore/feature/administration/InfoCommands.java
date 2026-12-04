package team.korscripterdev.smpcore.feature.administration;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import team.korscripterdev.smpcore.command.CommandCall;
import team.korscripterdev.smpcore.command.CommandFailure;
import team.korscripterdev.smpcore.command.CommandSettings;
import team.korscripterdev.smpcore.command.CommandSpec;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.dialog.MainMenu;
import team.korscripterdev.smpcore.player.KnownPlayer;
import team.korscripterdev.smpcore.util.Times;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class InfoCommands {

    private static final int HELP_PAGE_SIZE = 10;

    private final SMPCore core;

    InfoCommands(SMPCore core) {
        this.core = core;
    }

    void menuOrHelp(CommandCall call) throws CommandFailure {
        if (call.size() == 0 && call.sender() instanceof Player player && call.has("smpcore.menu")) {
            core.mainMenu().open(player);
            return;
        }
        help(call);
    }

    void menu(CommandCall call) throws CommandFailure {
        core.mainMenu().open(call.player());
    }

    void adminMenu(CommandCall call) throws CommandFailure {
        Player player = call.player();
        call.require(AdministrationModule.P + "menu");
        core.mainMenu().open(player, MainMenu.Section.ADMIN);
    }

    void version(CommandCall call) {
        call.reply("admin.version", Placeholder.unparsed("version", core.plugin().getPluginMeta().getVersion()),
                Placeholder.unparsed("server", Bukkit.getVersion()));
    }

    /** Lists the commands the sender can use, optionally filtered by a search term, ten per page. */
    void help(CommandCall call) {
        String query = "";
        int page = 1;
        for (String arg : call.args()) {
            if (arg.matches("\\d{1,4}")) {
                page = Integer.parseInt(arg);
            } else {
                query = arg.toLowerCase(Locale.ROOT);
            }
        }
        String search = query;
        List<CommandSpec> visible = new ArrayList<>();
        for (CommandSpec spec : core.commands().visibleTo(call.sender())) {
            CommandSettings settings = core.commands().settings(spec.id());
            String description = spec.feature().isEmpty() ? "" : core.messages().plain(call.sender(), "feature." + spec.feature());
            if (search.isEmpty() || settings.labels().stream().anyMatch(l -> l.contains(search))
                    || description.toLowerCase(Locale.ROOT).contains(search)) {
                visible.add(spec);
            }
        }
        int pages = Math.max(1, (visible.size() + HELP_PAGE_SIZE - 1) / HELP_PAGE_SIZE);
        page = Math.max(1, Math.min(page, pages));
        call.reply("admin.help.header", Placeholder.unparsed("page", String.valueOf(page)),
                Placeholder.unparsed("pages", String.valueOf(pages)));
        if (visible.isEmpty()) {
            call.reply("admin.help.none");
            return;
        }
        for (CommandSpec spec : visible.subList((page - 1) * HELP_PAGE_SIZE, Math.min(visible.size(), page * HELP_PAGE_SIZE))) {
            CommandSettings settings = core.commands().settings(spec.id());
            String labels = "/" + settings.name() + (settings.shortName().equals(settings.name()) ? "" : ", /" + settings.shortName());
            Component description = spec.feature().isEmpty() ? Component.empty()
                    : core.messages().render(call.sender(), "feature." + spec.feature());
            call.sender().sendMessage(core.messages().render(call.sender(), "admin.help.entry",
                    Placeholder.unparsed("command", labels), Placeholder.component("description", description))
                    .clickEvent(ClickEvent.suggestCommand("/" + settings.name() + " ")));
        }
    }

    void player(CommandCall call) throws CommandFailure {
        KnownPlayer target = call.known(0);
        Player online = Bukkit.getPlayer(target.uuid());
        String locale = core.messages().chosenLocale(target.uuid());
        call.reply("admin.player.info",
                Placeholder.unparsed("player", target.name()),
                Placeholder.unparsed("uuid", target.uuid().toString()),
                Placeholder.unparsed("first_join", Times.date(target.firstJoin())),
                Placeholder.unparsed("last_seen", online != null ? "-" : Times.date(target.lastSeen())),
                Placeholder.unparsed("playtime", Times.hours(core.players().playtimeSeconds(target.uuid()))),
                Placeholder.unparsed("language", locale == null ? "auto" : locale),
                Placeholder.component("status", core.messages().render(call.sender(), online != null ? "admin.player.online" : "admin.player.offline")),
                Placeholder.component("superadmin", core.messages().render(call.sender(),
                        core.superAdmins().isSuperAdmin(target.uuid()) ? "admin.answer-yes" : "admin.answer-no")));
    }

    List<String> suggestPlayers(CommandCall call) {
        return List.copyOf(core.players().names());
    }
}
