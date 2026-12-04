package team.korscripterdev.smpcore.module;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;
import team.korscripterdev.smpcore.command.CommandRegistry;
import team.korscripterdev.smpcore.configuration.YamlFile;
import team.korscripterdev.smpcore.core.ServiceRegistry;
import team.korscripterdev.smpcore.storage.Database;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Enables modules in dependency order and isolates failures: a module that throws while enabling is
 * cleaned up and reported without stopping the others.
 */
public final class ModuleManager {

    public enum State { DISABLED, ENABLED, FAILED }

    private final Plugin plugin;
    private final Logger logger;
    private final Path modulesDirectory;
    private final Database database;
    private final ServiceRegistry services;
    private final CommandRegistry commands;
    private final Function<String, InputStream> resources;
    private final Map<String, SmpModule> modules = new LinkedHashMap<>();
    private final Map<String, ModuleContext> contexts = new LinkedHashMap<>();
    private final Map<String, State> states = new LinkedHashMap<>();
    private final Map<String, String> failures = new LinkedHashMap<>();
    private final Set<String> migrated = new HashSet<>();
    private YamlFile stateFile;

    public ModuleManager(Plugin plugin, Path modulesDirectory, Database database, ServiceRegistry services,
                         CommandRegistry commands, Function<String, InputStream> resources) {
        this.plugin = plugin;
        this.logger = plugin.getLogger();
        this.modulesDirectory = modulesDirectory;
        this.database = database;
        this.services = services;
        this.commands = commands;
        this.resources = resources;
    }

    public void register(SmpModule module) {
        if (modules.putIfAbsent(module.id(), module) != null) {
            throw new IllegalStateException("Module " + module.id() + " registered twice");
        }
        states.put(module.id(), State.DISABLED);
    }

    public Collection<SmpModule> modules() {
        return List.copyOf(modules.values());
    }

    public SmpModule module(String id) {
        return modules.get(id);
    }

    public boolean isEnabled(String id) {
        return states.get(id) == State.ENABLED;
    }

    public State state(String id) {
        return states.getOrDefault(id, State.DISABLED);
    }

    public String failure(String id) {
        return failures.get(id);
    }

    /** Reads modules.yml, adding an entry for every module that is not listed yet. */
    public void loadStateFile(YamlFile file) throws Exception {
        this.stateFile = file;
        file.load();
        boolean changed = false;
        for (SmpModule module : modules.values()) {
            String path = "modules." + module.id();
            if (!file.yaml().contains(path)) {
                file.yaml().set(path, module.enabledByDefault());
                changed = true;
            }
        }
        if (changed) {
            file.save();
        }
    }

    public boolean wantsEnabled(String id) {
        SmpModule module = modules.get(id);
        return module != null && (module.required() || stateFile == null
                || stateFile.yaml().getBoolean("modules." + id, module.enabledByDefault()));
    }

    public List<String> enableOrder() {
        List<String> order = new ArrayList<>();
        Set<String> visiting = new HashSet<>();
        for (String id : modules.keySet()) {
            visit(id, order, visiting);
        }
        return order;
    }

    private void visit(String id, List<String> order, Set<String> visiting) {
        if (order.contains(id)) {
            return;
        }
        if (!visiting.add(id)) {
            throw new IllegalStateException("Module dependency cycle at " + id);
        }
        SmpModule module = modules.get(id);
        if (module != null) {
            for (String dependency : module.dependencies()) {
                visit(dependency, order, visiting);
            }
            order.add(id);
        }
        visiting.remove(id);
    }

    public void enableConfigured() {
        for (String id : enableOrder()) {
            if (wantsEnabled(id)) {
                enable(id);
            }
        }
    }

    public boolean enable(String id) {
        SmpModule module = modules.get(id);
        if (module == null) {
            return false;
        }
        if (isEnabled(id)) {
            return true;
        }
        for (String dependency : module.dependencies()) {
            if (!isEnabled(dependency)) {
                fail(id, "requires module " + dependency);
                return false;
            }
        }
        ModuleContext context = null;
        try {
            if (migrated.add(id)) {
                database.migrate(id, module.migrations());
            }
            YamlFile config = new YamlFile(modulesDirectory.resolve(id).resolve("config.yml"));
            try (InputStream defaults = resources.apply("modules/" + id + "/config.yml")) {
                config.installDefaults(defaults);
            }
            context = new ModuleContext(id, plugin, config, services, commands);
            contexts.put(id, context);
            states.put(id, State.ENABLED);
            module.enable(context);
            for (String problem : context.settings().problems()) {
                logger.warning(problem);
            }
            failures.remove(id);
            return true;
        } catch (Exception | LinkageError e) {
            migrated.remove(id);
            if (context != null) {
                try {
                    module.disable(context);
                } catch (RuntimeException ignored) {
                    // the module never finished enabling
                }
                context.close();
            }
            contexts.remove(id);
            logger.log(Level.SEVERE, "Module " + id + " could not be enabled", e);
            fail(id, e.toString());
            return false;
        }
    }

    private void fail(String id, String reason) {
        states.put(id, State.FAILED);
        failures.put(id, reason);
        logger.warning("Module " + id + " is not running: " + reason);
    }

    /** Disables a module and every enabled module that depends on it. Returns the ids that were disabled. */
    public List<String> disable(String id) {
        List<String> disabled = new ArrayList<>();
        SmpModule module = modules.get(id);
        if (module == null || module.required()) {
            return disabled;
        }
        Deque<String> stack = new ArrayDeque<>();
        collectDependents(id, stack, new HashSet<>());
        while (!stack.isEmpty()) {
            String next = stack.pop();
            if (isEnabled(next)) {
                stop(next);
                disabled.add(next);
            }
        }
        return disabled;
    }

    private void collectDependents(String id, Deque<String> stack, Set<String> seen) {
        if (!seen.add(id)) {
            return;
        }
        stack.push(id);
        for (SmpModule other : modules.values()) {
            if (other.dependencies().contains(id)) {
                collectDependents(other.id(), stack, seen);
            }
        }
    }

    private void stop(String id) {
        SmpModule module = modules.get(id);
        ModuleContext context = contexts.remove(id);
        try {
            if (context != null) {
                module.disable(context);
            }
        } catch (RuntimeException e) {
            logger.log(Level.SEVERE, "Module " + id + " failed while disabling", e);
        } finally {
            if (context != null) {
                context.close();
            }
            states.put(id, State.DISABLED);
        }
    }

    public void persistState(String id, boolean enabled) throws Exception {
        if (stateFile != null) {
            stateFile.yaml().set("modules." + id, enabled);
            stateFile.save();
        }
    }

    /**
     * Re-reads a module's config.yml. Parse errors leave the running configuration untouched; if the module
     * rejects the new values the previous ones are restored.
     */
    public List<String> reload(String id) {
        List<String> problems = new ArrayList<>();
        ModuleContext context = contexts.get(id);
        if (context == null) {
            return problems;
        }
        YamlConfiguration previous = context.config().yaml();
        YamlConfiguration parsed;
        try {
            parsed = context.config().parse();
        } catch (Exception e) {
            problems.add("modules/" + id + "/config.yml: " + e.getMessage());
            return problems;
        }
        context.config().replace(parsed);
        context.refreshSettings();
        try {
            modules.get(id).reload(context);
            problems.addAll(context.settings().problems());
        } catch (Exception e) {
            context.config().replace(previous);
            context.refreshSettings();
            problems.add("Module " + id + " rejected its new configuration: " + e.getMessage());
            try {
                modules.get(id).reload(context);
            } catch (Exception again) {
                logger.log(Level.SEVERE, "Module " + id + " could not restore its previous configuration", again);
            }
        }
        return problems;
    }

    public void disableAll() {
        List<String> order = new ArrayList<>(enableOrder());
        java.util.Collections.reverse(order);
        for (String id : order) {
            if (isEnabled(id)) {
                stop(id);
            }
        }
    }
}
