package team.korscripterdev.smpcore;

import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.java.JavaPlugin;
import team.korscripterdev.smpcore.audit.AuditLog;
import team.korscripterdev.smpcore.audit.LogCategory;
import team.korscripterdev.smpcore.bootstrap.EscMenu;
import team.korscripterdev.smpcore.bootstrap.SMPCoreBootstrap;
import team.korscripterdev.smpcore.command.CommandRegistry;
import team.korscripterdev.smpcore.configuration.YamlFile;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.core.ServiceRegistry;
import team.korscripterdev.smpcore.dialog.Dialogs;
import team.korscripterdev.smpcore.dialog.MainMenu;
import team.korscripterdev.smpcore.gui.MenuListener;
import team.korscripterdev.smpcore.lifecycle.CoreBootstrap;
import team.korscripterdev.smpcore.interactive.DisplayPreferences;
import team.korscripterdev.smpcore.interactive.Interactions;
import team.korscripterdev.smpcore.lifecycle.CoreSettings;
import team.korscripterdev.smpcore.lifecycle.LanguageInstaller;
import team.korscripterdev.smpcore.lifecycle.ReloadService;
import team.korscripterdev.smpcore.localization.LanguageStore;
import team.korscripterdev.smpcore.localization.Messages;
import team.korscripterdev.smpcore.module.Declarations;
import team.korscripterdev.smpcore.module.ModuleManager;
import team.korscripterdev.smpcore.module.SmpModule;
import team.korscripterdev.smpcore.permission.PermissionService;
import team.korscripterdev.smpcore.pausemenu.PauseMenus;
import team.korscripterdev.smpcore.player.PlayerDirectory;
import team.korscripterdev.smpcore.registry.FeatureDefinition;
import team.korscripterdev.smpcore.registry.FeatureRegistry;
import team.korscripterdev.smpcore.security.SuperAdmins;
import team.korscripterdev.smpcore.storage.Database;
import team.korscripterdev.smpcore.util.BundledResources;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

public final class SMPCorePlugin extends JavaPlugin implements Listener {

    private SMPCore core;
    private ReloadService reloads;
    private Database database;
    private AuditLog audit;
    private PermissionService permissions;
    private PauseMenus pauseMenus;

    @Override
    public void onEnable() {
        try {
            start();
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "SMPCore could not start and has been disabled", e);
            Bukkit.getPluginManager().disablePlugin(this);
        }
    }

    private void start() throws Exception {
        Path data = getDataFolder().toPath();
        Files.createDirectories(data);
        BundledResources resources = new BundledResources(getFile().toPath(), getClassLoader());

        YamlFile config = new YamlFile(data.resolve("config.yml"));
        try (InputStream in = resources.open("config.yml")) {
            config.installDefaults(in);
        }
        int addedKeys = LanguageInstaller.install(resources, data, "languages/", getLogger());
        if (addedKeys > 0) {
            getLogger().info("Added " + addedKeys + " new translation keys to the language files");
        }
        List<String> languageProblems = new ArrayList<>();
        LanguageStore store = LanguageStore.load(data.resolve("languages"), languageProblems);
        languageProblems.forEach(getLogger()::warning);
        Messages messages = new Messages(getLogger(), store);

        audit = new AuditLog(data.resolve("logs"), getLogger());
        SuperAdmins superAdmins = new SuperAdmins(new YamlFile(data.resolve("superadmins.yml")));
        try (InputStream in = resources.open("superadmins.yml")) {
            superAdmins.load(in).forEach(getLogger()::warning);
        }
        permissions = new PermissionService(superAdmins);

        database = new Database(getLogger());
        database.open(data.resolve("database").resolve("smpcore.db"));
        database.migrate("players", PlayerDirectory.MIGRATIONS);
        PlayerDirectory players = new PlayerDirectory(database, messages);
        players.loadAll();

        FeatureRegistry features = new FeatureRegistry();
        CommandRegistry commands = new CommandRegistry(getLogger(), messages, permissions, players, features, audit);
        ServiceRegistry services = new ServiceRegistry();
        Dialogs dialogs = new Dialogs(this, messages);
        MainMenu mainMenu = new MainMenu(dialogs, messages, permissions, features);
        database.migrate("interactive", DisplayPreferences.MIGRATIONS);
        DisplayPreferences displayPreferences = new DisplayPreferences(database);
        displayPreferences.loadAll();
        Interactions interactions = new Interactions(this, messages, commands, permissions, displayPreferences);
        commands.followUps((sender, buttons) -> interactions.sendRow(sender, null, buttons));
        core = new SMPCore(this, data, resources, config, messages, superAdmins, permissions, features, commands,
                database, audit, players, services, dialogs, mainMenu, interactions);

        CoreSettings settings = CoreSettings.read(config.yaml(), store.locales());
        settings.problems().forEach(getLogger()::warning);
        CoreBootstrap.applySettings(core, settings);
        audit.prune(settings.logRetention());

        ModuleManager modules = new ModuleManager(this, data.resolve("modules"), database, services, commands, resources::open);
        core.attachModules(modules);
        reloads = new ReloadService(core);
        for (SmpModule module : Modules.create(core, reloads)) {
            modules.register(module);
        }
        declareAll(modules);

        YamlFile featureFile = new YamlFile(data.resolve("features.yml"));
        try (InputStream in = resources.open("features.yml")) {
            featureFile.installDefaults(in);
        }
        features.setDisabled(featureFile.yaml().getStringList("disabled"));
        features.bindModuleState(modules::isEnabled);
        commands.bindModuleState(modules::isEnabled);
        commands.loadSettings(data.resolve("commands"), true).forEach(getLogger()::warning);
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> commands.registerAll(event.registrar()));

        Bukkit.getPluginManager().registerEvents(new MenuListener(), this);
        Bukkit.getPluginManager().registerEvents(players, this);
        Bukkit.getPluginManager().registerEvents(this, this);

        YamlFile moduleFile = new YamlFile(data.resolve("modules.yml"));
        try (InputStream in = resources.open("modules.yml")) {
            moduleFile.installDefaults(in);
        }
        modules.loadStateFile(moduleFile);
        modules.enableConfigured();
        pauseMenus = PauseMenus.start(core);

        long enabled = modules.modules().stream().filter(m -> modules.isEnabled(m.id())).count();
        getLogger().info("Enabled " + enabled + " of " + modules.modules().size() + " modules, "
                + features.all().size() + " features, " + commands.specs().size() + " commands, "
                + store.locales().size() + " languages");
        audit.log(LogCategory.SYSTEM, "server", "enable", getPluginMeta().getVersion());
    }

    private void declareAll(ModuleManager modules) {
        Messages messages = core.messages();
        for (SmpModule module : modules.modules()) {
            Declarations declarations = new Declarations(module.id());
            module.declare(declarations);
            for (FeatureDefinition feature : declarations.builtFeatures()) {
                core.features().register(feature);
            }
            declarations.builtCommands().forEach(core.commands()::declare);
            for (Declarations.PermissionDeclaration permission : declarations.permissions()) {
                String description = "";
                if (!permission.feature().isEmpty()) {
                    String raw = messages.raw(messages.serverLocale(), "feature." + permission.feature());
                    if (raw != null) {
                        description = PlainTextComponentSerializer.plainText().serialize(messages.deserialize(raw));
                    }
                }
                permissions.register(permission.node(), description, permission.def(), Map.of());
            }
        }
        permissions.register("smpcore.bypass.cooldown", "", PermissionDefault.OP, Map.of());
        permissions.register("smpcore.bypass.world", "", PermissionDefault.OP, Map.of());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        if (core != null) {
            core.interactions().forget(event.getPlayer().getUniqueId());
        }
    }

    @EventHandler
    public void onCustomClick(PlayerCustomClickEvent event) {
        boolean fullMenu = event.getIdentifier().equals(SMPCoreBootstrap.OPEN_MENU);
        String entry = EscMenu.entryOf(event.getIdentifier()).orElse(null);
        if (!fullMenu && entry == null) {
            return;
        }
        if (event.getCommonConnection() instanceof PlayerGameConnection connection) {
            core.sync(() -> {
                if (!connection.getPlayer().isOnline()) {
                    return;
                }
                if (fullMenu) {
                    core.mainMenu().open(connection.getPlayer());
                } else {
                    core.mainMenu().openEntry(connection.getPlayer(), entry);
                }
            });
        }
    }

    @Override
    public void onDisable() {
        if (pauseMenus != null) {
            pauseMenus.stop();
        }
        if (core != null && core.modules() != null) {
            core.modules().disableAll();
        }
        if (core != null) {
            core.players().saveOnline(Bukkit.getOnlinePlayers());
        }
        if (permissions != null) {
            permissions.unregisterAll();
        }
        if (database != null) {
            database.close();
        }
        if (audit != null) {
            audit.log(LogCategory.SYSTEM, "server", "disable", "");
            audit.close();
        }
    }

    public SMPCore core() {
        return core;
    }

    public ReloadService reloads() {
        return reloads;
    }
}
