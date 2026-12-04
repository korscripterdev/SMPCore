package team.korscripterdev.smpcore.feature.administration;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import team.korscripterdev.smpcore.command.CommandCall;
import team.korscripterdev.smpcore.command.CommandFailure;
import team.korscripterdev.smpcore.command.CommandSettings;
import team.korscripterdev.smpcore.command.CommandSpec;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.dialog.MainMenu;
import team.korscripterdev.smpcore.interactive.Button;
import team.korscripterdev.smpcore.interactive.ButtonGroup;
import team.korscripterdev.smpcore.interactive.ButtonRole;
import team.korscripterdev.smpcore.interactive.PageView;
import team.korscripterdev.smpcore.player.KnownPlayer;
import team.korscripterdev.smpcore.util.Times;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class InfoCommands {

    private static final int HELP_PAGE_SIZE = 10;
    private static final String M = AdministrationModule.ID;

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
        PageView view = PageView.of(visible.size(), HELP_PAGE_SIZE, page);
        call.reply("admin.help.header", Placeholder.unparsed("page", String.valueOf(view.page())),
                Placeholder.unparsed("pages", String.valueOf(view.pages())));
        Button searchButton = Button.suggest(ButtonRole.INFO, "interactive.button.search", "smpcore", "help")
                .hover("admin.help.hover-search").optional();
        Button clearButton = Button.run(ButtonRole.WARNING, "interactive.button.clear-search", "smpcore", "help")
                .hover("admin.help.hover-clear").showIf(!search.isEmpty());
        if (visible.isEmpty()) {
            core.interactions().send(call.sender(), M, "admin.help.none", new TagResolver[0], searchButton, clearButton);
            return;
        }
        for (CommandSpec spec : view.slice(visible)) {
            CommandSettings settings = core.commands().settings(spec.id());
            String labels = "/" + settings.name() + (settings.shortName().equals(settings.name()) ? "" : ", /" + settings.shortName());
            Component description = spec.feature().isEmpty() ? Component.empty()
                    : core.messages().render(call.sender(), "feature." + spec.feature());
            call.sender().sendMessage(core.interactions().link(call.sender(), M, core.messages().render(call.sender(), "admin.help.entry",
                            Placeholder.unparsed("command", labels), Placeholder.component("description", description)),
                    Button.suggest(ButtonRole.INFO, "interactive.button.use", spec.id()).group(ButtonGroup.DETAILS)
                            .hover("interactive.hover-suggest")));
        }
        core.interactions().sendPageBar(call.sender(), M, view, "smpcore",
                p -> search.isEmpty() ? new String[]{"help", String.valueOf(p)} : new String[]{"help", search, String.valueOf(p)},
                search, searchButton, clearButton);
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
        // Profile shortcuts into other modules; each only shows when that command exists and the viewer may use it.
        String name = target.name();
        core.interactions().sendRow(call.sender(), M,
                Button.copy(ButtonRole.INFO, "interactive.button.copy-uuid", target.uuid().toString()).group(ButtonGroup.DETAILS)
                        .hover("interactive.hover-copy"),
                Button.run(ButtonRole.INFO, "interactive.button.balance", "balance", name).group(ButtonGroup.DETAILS),
                Button.run(ButtonRole.INFO, "interactive.button.transactions", "transactions", name).group(ButtonGroup.DETAILS),
                Button.run(ButtonRole.INFO, "interactive.button.teleports", "teleportaudit", name).group(ButtonGroup.DETAILS),
                Button.run(ButtonRole.INFO, "interactive.button.kills", "killstats", name).group(ButtonGroup.DETAILS),
                Button.run(ButtonRole.WARNING, "interactive.button.teleport-to", "teleportto", name).showIf(online != null));
    }

    List<String> suggestPlayers(CommandCall call) {
        return List.copyOf(core.players().names());
    }
}
