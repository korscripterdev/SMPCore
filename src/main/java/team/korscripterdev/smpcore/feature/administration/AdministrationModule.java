package team.korscripterdev.smpcore.feature.administration;

import net.kyori.adventure.text.Component;
import org.bukkit.permissions.PermissionDefault;
import team.korscripterdev.smpcore.command.SubcommandRouter;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.dialog.MainMenu;
import team.korscripterdev.smpcore.lifecycle.ReloadService;
import team.korscripterdev.smpcore.module.Declarations;
import team.korscripterdev.smpcore.module.ModuleContext;
import team.korscripterdev.smpcore.module.SmpModule;

import java.util.List;

/**
 * Core administration: /smpcore, module and feature switches, reloads, languages and super administrators.
 * This module cannot be disabled.
 */
public final class AdministrationModule implements SmpModule {

    public static final String ID = "administration";
    static final String P = "smpcore.admin.";

    private final SMPCore core;
    private final ReloadService reloads;

    public AdministrationModule(SMPCore core, ReloadService reloads) {
        this.core = core;
        this.reloads = reloads;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public boolean required() {
        return true;
    }

    @Override
    public void declare(Declarations d) {
        ReloadCommands reload = new ReloadCommands(core, reloads);
        ModuleCommands modules = new ModuleCommands(core);
        FeatureCommands features = new FeatureCommands(core);
        LanguageCommands language = new LanguageCommands(core);
        SuperAdminCommands superAdmins = new SuperAdminCommands(core);
        InfoCommands info = new InfoCommands(core);
        DisplayCommands display = new DisplayCommands(core);
        ButtonSettingsCommands buttonSettings = new ButtonSettingsCommands(core, reloads);

        SubcommandRouter router = new SubcommandRouter()
                .fallback(info::menuOrHelp)
                .route("menu", List.of("m"), "smpcore.menu", "", info::menu)
                .route("help", List.of("h", "?"), "", "[{query}]", info::help)
                .route("version", List.of("v", "ver"), P + "version", "", info::version)
                .route("admin", List.of("a"), P + "menu", "", info::adminMenu)
                .route("player", List.of("p"), P + "player.info", "{player}", info::player, info::suggestPlayers)
                .route("reload", List.of("rl"), P + "reload", "[{target}]", reload::execute, reload)
                .route("modules", List.of("mod", "module"), P + "modules", "[list|info|enable|disable] [{module}]",
                        modules::execute, modules)
                .route("features", List.of("ft", "feature"), P + "features", "[list|info|enable|disable|stats|export] [{feature}]",
                        features::execute, features)
                .route("language", List.of("lang", "l"), "smpcore.language", "[list|set|reset] [{language}] [{player}]",
                        language::execute, language)
                .route("superadmin", List.of("sa"), P + "superadmin.list", "[list|add|remove] [{player}]",
                        superAdmins::execute, superAdmins)
                .route("buttons", List.of("btn", "display"), "smpcore.buttons", "[full|simple|text|reset]",
                        display::buttons, display)
                .route("interactive", List.of("ia", "buttonsettings"), ButtonSettingsCommands.PERMISSION,
                        "[show|set|reset] [{setting}] [{value}]", buttonSettings::execute, buttonSettings)
                .route("confirm", List.of("yes"), "", "", display::confirm)
                .route("cancel", List.of("no"), "", "", display::cancel);

        d.command("smpcore", "sc").id("smpcore").feature("command").router(router);
        d.command("admin", "adm").id("admin").feature("admin-menu").permission(P + "menu").playerOnly()
                .handler(info::adminMenu);

        d.feature("command").command("smpcore");
        d.feature("menu").permission("smpcore.menu").command("smpcore").gui("dialog:menu").setting("esc-menu.enabled");
        d.feature("esc-menu").permission("smpcore.menu").gui("dialog:pause-screen").setting("esc-menu.enabled");
        d.feature("quick-actions").permission("smpcore.menu").gui("dialog:quick-actions").setting("esc-menu.quick-actions");
        d.feature("admin-menu").permission(P + "menu").command("admin").gui("dialog:admin");
        d.feature("help").command("smpcore");
        d.feature("help-search").command("smpcore");
        d.feature("version").permission(P + "version").command("smpcore");
        d.feature("player-info").permission(P + "player.info").command("smpcore");
        d.feature("reload-all").permission(P + "reload").command("smpcore");
        d.feature("reload-config").permission(P + "reload").command("smpcore");
        d.feature("reload-languages").permission(P + "reload").command("smpcore");
        d.feature("reload-commands").permission(P + "reload").command("smpcore");
        d.feature("reload-permissions").permission(P + "reload").command("smpcore");
        d.feature("reload-features").permission(P + "reload").command("smpcore");
        d.feature("reload-modules").permission(P + "reload").command("smpcore");
        d.feature("reload-module").permission(P + "reload").command("smpcore");
        d.feature("reload-validate").permission(P + "reload").command("smpcore");
        d.feature("reload-rollback").permission(P + "reload").command("smpcore");
        d.feature("reload-status").permission(P + "reload").command("smpcore");
        d.feature("module-list").permission(P + "modules").command("smpcore").gui("dialog:modules");
        d.feature("module-info").permission(P + "modules").command("smpcore");
        d.feature("module-toggle").permission(P + "modules.toggle").command("smpcore").gui("dialog:modules");
        d.feature("feature-list").permission(P + "features").command("smpcore");
        d.feature("feature-info").permission(P + "features").command("smpcore");
        d.feature("feature-toggle").permission(P + "features.toggle").command("smpcore");
        d.feature("feature-stats").permission(P + "features").command("smpcore");
        d.feature("feature-export").permission(P + "features").command("smpcore");
        d.feature("language-list").permission("smpcore.language").command("smpcore");
        d.feature("language-select").permission("smpcore.language").command("smpcore").gui("dialog:language");
        d.feature("language-reset").permission("smpcore.language").command("smpcore");
        d.feature("language-others").permission(P + "language.others").command("smpcore");
        d.feature("language-client-detect").setting("language.detect-client");
        d.feature("language-forced").setting("language.forced");
        d.feature("chat-buttons").permission("smpcore.buttons").command("smpcore").gui("dialog:buttons").setting("interactive.enabled");
        d.feature("chat-buttons-admin").permission(ButtonSettingsCommands.PERMISSION).command("smpcore")
                .gui("dialog:button-settings").setting("interactive");
        d.feature("chat-confirm").command("smpcore").setting("interactive.confirm-important-actions");
        d.feature("superadmin-list").permission(P + "superadmin.list").command("smpcore");
        d.feature("superadmin-manage").command("smpcore").setting("superadmins.yml");
        d.feature("superadmin-bypass").setting("grant-all-smpcore-permissions");
        d.feature("command-cooldowns").setting("commands/*.yml:cooldown");
        d.feature("command-world-limits").setting("commands/*.yml:disabled-worlds");
        d.feature("command-labels").setting("commands/*.yml:name");
        d.feature("command-toggle").setting("commands/*.yml:enabled");
        d.feature("command-log").setting("commands/*.yml:log");
        d.feature("audit-log").setting("logging.categories");
        d.feature("log-retention").setting("logging.retention");
        d.feature("performance-mode").setting("performance.mode");

        d.permission("smpcore.menu", PermissionDefault.TRUE, "menu");
        d.permission("smpcore.language", PermissionDefault.TRUE, "language-select");
        d.permission("smpcore.buttons", PermissionDefault.TRUE, "chat-buttons");
        d.permission(P + "menu", PermissionDefault.OP, "admin-menu");
        d.permission(ButtonSettingsCommands.PERMISSION, PermissionDefault.OP, "chat-buttons-admin");
        d.permission(P + "version", PermissionDefault.OP, "version");
        d.permission(P + "player.info", PermissionDefault.OP, "player-info");
        d.permission(P + "reload", PermissionDefault.OP, "reload-all");
        d.permission(P + "modules", PermissionDefault.OP, "module-list");
        d.permission(P + "modules.toggle", PermissionDefault.OP, "module-toggle");
        d.permission(P + "features", PermissionDefault.OP, "feature-list");
        d.permission(P + "features.toggle", PermissionDefault.OP, "feature-toggle");
        d.permission(P + "language.others", PermissionDefault.OP, "language-others");
        d.permission(P + "superadmin.list", PermissionDefault.OP, "superadmin-list");
        d.permission(P + "see-hidden", PermissionDefault.OP, "");
    }

    @Override
    public void enable(ModuleContext context) {
        LanguageCommands language = new LanguageCommands(core);
        ModuleCommands modules = new ModuleCommands(core);
        MainMenu menu = core.mainMenu();
        menu.add(new MainMenu.Entry("language", MainMenu.Section.PLAYER, 900, ID + ".language-select", "smpcore.language",
                p -> core.messages().render(p, "admin.menu.language"), p -> core.messages().render(p, "admin.menu.language-tooltip"),
                language::openDialog));
        menu.add(new MainMenu.Entry("buttons", MainMenu.Section.PLAYER, 910, ID + ".chat-buttons", "smpcore.buttons",
                p -> core.messages().render(p, "interactive.dialog-title"), p -> core.messages().render(p, "interactive.dialog-body"),
                new DisplayCommands(core)::openDialog));
        menu.add(new MainMenu.Entry("modules", MainMenu.Section.ADMIN, 10, ID + ".module-list", P + "modules",
                p -> core.messages().render(p, "admin.menu.modules"), p -> Component.empty(), modules::openDialog));
        menu.add(new MainMenu.Entry("button-settings", MainMenu.Section.ADMIN, 30, ID + ".chat-buttons-admin",
                ButtonSettingsCommands.PERMISSION, p -> core.messages().render(p, "admin.buttons.title"),
                p -> core.messages().render(p, "admin.buttons.body"), new ButtonSettingsCommands(core, reloads)::openMenu));
        menu.add(new MainMenu.Entry("reload", MainMenu.Section.ADMIN, 20, ID + ".reload-all", P + "reload",
                p -> core.messages().render(p, "admin.menu.reload"), p -> Component.empty(),
                p -> new ReloadCommands(core, reloads).reloadFromMenu(p)));
        context.onClose(() -> {
            menu.remove("language");
            menu.remove("buttons");
            menu.remove("modules");
            menu.remove("reload");
            menu.remove("button-settings");
        });
    }
}
