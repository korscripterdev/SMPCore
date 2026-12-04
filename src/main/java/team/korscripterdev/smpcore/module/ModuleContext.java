package team.korscripterdev.smpcore.module;

import org.bukkit.Bukkit;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import team.korscripterdev.smpcore.command.CommandGuard;
import team.korscripterdev.smpcore.command.CommandRegistry;
import team.korscripterdev.smpcore.configuration.SettingsReader;
import team.korscripterdev.smpcore.configuration.YamlFile;
import team.korscripterdev.smpcore.core.ServiceRegistry;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Everything a module registers while enabled. Closing the context unregisters listeners, cancels tasks,
 * removes services and guards, so disabling a module leaves nothing running.
 */
public final class ModuleContext {

    private final String moduleId;
    private final Plugin plugin;
    private final YamlFile config;
    private final ServiceRegistry services;
    private final CommandRegistry commands;
    private final Logger logger;
    private final List<Listener> listeners = new ArrayList<>();
    private final List<BukkitTask> tasks = new ArrayList<>();
    private final List<Runnable> closers = new ArrayList<>();
    private SettingsReader settings;
    private boolean closed;

    ModuleContext(String moduleId, Plugin plugin, YamlFile config, ServiceRegistry services, CommandRegistry commands) {
        this.moduleId = moduleId;
        this.plugin = plugin;
        this.config = config;
        this.services = services;
        this.commands = commands;
        this.logger = plugin.getLogger();
        refreshSettings();
    }

    public String moduleId() {
        return moduleId;
    }

    public Plugin plugin() {
        return plugin;
    }

    public YamlFile config() {
        return config;
    }

    /** Typed access to modules/<id>/config.yml; problems are collected for reload reports. */
    public SettingsReader settings() {
        return settings;
    }

    void refreshSettings() {
        this.settings = new SettingsReader(config.yaml(), "modules/" + moduleId + "/config.yml");
    }

    public void listen(Listener listener) {
        Bukkit.getPluginManager().registerEvents(listener, plugin);
        listeners.add(listener);
    }

    public BukkitTask timer(Runnable task, long delayTicks, long periodTicks) {
        BukkitTask handle = Bukkit.getScheduler().runTaskTimer(plugin, guarded(task), delayTicks, periodTicks);
        tasks.add(handle);
        return handle;
    }

    public BukkitTask later(Runnable task, long delayTicks) {
        BukkitTask handle = Bukkit.getScheduler().runTaskLater(plugin, guarded(task), delayTicks);
        tasks.add(handle);
        tasks.removeIf(BukkitTask::isCancelled);
        return handle;
    }

    public <T> void provide(Class<T> type, T implementation) {
        services.register(type, implementation);
        closers.add(() -> services.unregister(type, implementation));
    }

    public void guard(CommandGuard guard) {
        commands.addGuard(guard);
        closers.add(() -> commands.removeGuard(guard));
    }

    public void onClose(Runnable closer) {
        closers.add(closer);
    }

    private Runnable guarded(Runnable task) {
        return () -> {
            try {
                task.run();
            } catch (RuntimeException e) {
                logger.log(Level.SEVERE, "Task in module " + moduleId + " failed", e);
            }
        };
    }

    void close() {
        if (closed) {
            return;
        }
        closed = true;
        for (Listener listener : listeners) {
            HandlerList.unregisterAll(listener);
        }
        listeners.clear();
        for (BukkitTask task : tasks) {
            task.cancel();
        }
        tasks.clear();
        for (int i = closers.size() - 1; i >= 0; i--) {
            try {
                closers.get(i).run();
            } catch (RuntimeException e) {
                logger.log(Level.WARNING, "Cleanup in module " + moduleId + " failed", e);
            }
        }
        closers.clear();
    }
}
