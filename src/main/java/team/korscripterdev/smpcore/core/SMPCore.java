package team.korscripterdev.smpcore.core;

import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;
import team.korscripterdev.smpcore.audit.AuditLog;
import team.korscripterdev.smpcore.command.CommandRegistry;
import team.korscripterdev.smpcore.configuration.YamlFile;
import team.korscripterdev.smpcore.dialog.Dialogs;
import team.korscripterdev.smpcore.dialog.MainMenu;
import team.korscripterdev.smpcore.interactive.Interactions;
import team.korscripterdev.smpcore.localization.Messages;
import team.korscripterdev.smpcore.module.ModuleManager;
import team.korscripterdev.smpcore.permission.PermissionService;
import team.korscripterdev.smpcore.placeholder.PlaceholderRegistry;
import team.korscripterdev.smpcore.player.PlayerDirectory;
import team.korscripterdev.smpcore.registry.FeatureRegistry;
import team.korscripterdev.smpcore.security.SuperAdmins;
import team.korscripterdev.smpcore.storage.Database;
import team.korscripterdev.smpcore.util.BundledResources;

import java.nio.file.Path;
import java.util.logging.Logger;

/**
 * The shared services every module receives. Created once by the plugin; modules must not replace them.
 */
public final class SMPCore {

    private final JavaPlugin plugin;
    private final Path dataDirectory;
    private final BundledResources resources;
    private final YamlFile config;
    private final Messages messages;
    private final SuperAdmins superAdmins;
    private final PermissionService permissions;
    private final FeatureRegistry features;
    private final CommandRegistry commands;
    private final Database database;
    private final AuditLog audit;
    private final PlayerDirectory players;
    private final ServiceRegistry services;
    private final Dialogs dialogs;
    private final MainMenu mainMenu;
    private final Interactions interactions;
    private final PlaceholderRegistry placeholders;
    private ModuleManager modules;
    private volatile PerformanceMode performanceMode = PerformanceMode.BALANCED;

    public SMPCore(JavaPlugin plugin, Path dataDirectory, BundledResources resources, YamlFile config, Messages messages,
                   SuperAdmins superAdmins, PermissionService permissions, FeatureRegistry features,
                   CommandRegistry commands, Database database, AuditLog audit, PlayerDirectory players,
                   ServiceRegistry services, Dialogs dialogs, MainMenu mainMenu, Interactions interactions) {
        this.plugin = plugin;
        this.dataDirectory = dataDirectory;
        this.resources = resources;
        this.config = config;
        this.messages = messages;
        this.superAdmins = superAdmins;
        this.permissions = permissions;
        this.features = features;
        this.commands = commands;
        this.database = database;
        this.audit = audit;
        this.players = players;
        this.services = services;
        this.dialogs = dialogs;
        this.mainMenu = mainMenu;
        this.interactions = interactions;
        this.placeholders = new PlaceholderRegistry(features, messages, plugin.getLogger());
    }

    public void attachModules(ModuleManager modules) {
        if (this.modules != null) {
            throw new IllegalStateException("Modules already attached");
        }
        this.modules = modules;
    }

    public JavaPlugin plugin() { return plugin; }
    public Logger logger() { return plugin.getLogger(); }
    public Path dataDirectory() { return dataDirectory; }
    public BundledResources resources() { return resources; }
    public YamlFile config() { return config; }
    public Messages messages() { return messages; }
    public SuperAdmins superAdmins() { return superAdmins; }
    public PermissionService permissions() { return permissions; }
    public FeatureRegistry features() { return features; }
    public CommandRegistry commands() { return commands; }
    public Database database() { return database; }
    public AuditLog audit() { return audit; }
    public PlayerDirectory players() { return players; }
    public ServiceRegistry services() { return services; }
    public Dialogs dialogs() { return dialogs; }
    public MainMenu mainMenu() { return mainMenu; }
    public Interactions interactions() { return interactions; }
    public PlaceholderRegistry placeholders() { return placeholders; }
    public ModuleManager modules() { return modules; }
    public PerformanceMode performanceMode() { return performanceMode; }

    public void performanceMode(PerformanceMode mode) {
        this.performanceMode = mode;
    }

    /** Runs on the main thread: immediately when already there, otherwise on the next tick. */
    public void sync(Runnable task) {
        if (Bukkit.isPrimaryThread()) {
            task.run();
        } else if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, task);
        }
    }
}
