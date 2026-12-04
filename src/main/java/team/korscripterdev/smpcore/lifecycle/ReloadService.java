package team.korscripterdev.smpcore.lifecycle;

import org.bukkit.configuration.file.YamlConfiguration;
import team.korscripterdev.smpcore.audit.LogCategory;
import team.korscripterdev.smpcore.configuration.YamlFile;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.localization.LanguageStore;
import team.korscripterdev.smpcore.localization.Locales;
import team.korscripterdev.smpcore.localization.TranslationValidator;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * SMPCore's own reload. Every target is parsed and validated first; when validation fails the running
 * configuration stays as it was. Core files are snapshotted before each successful reload so the last
 * change can be rolled back.
 */
public final class ReloadService {

    public enum Target { ALL, CONFIG, LANGUAGES, COMMANDS, PERMISSIONS, FEATURES, MODULES }

    public record Result(boolean applied, List<String> problems, List<String> restartRequired) {
    }

    private static final List<String> SNAPSHOT_FILES = List.of("config.yml", "features.yml", "modules.yml", "superadmins.yml");

    private final SMPCore core;
    private Map<String, String> snapshot = Map.of();
    private Instant lastReload;
    private Result lastResult;

    public ReloadService(SMPCore core) {
        this.core = core;
    }

    public Instant lastReload() {
        return lastReload;
    }

    public Result lastResult() {
        return lastResult;
    }

    public boolean canRollback() {
        return !snapshot.isEmpty();
    }

    /** Checks everything without applying anything. */
    public List<String> validate() {
        List<String> problems = new ArrayList<>();
        try {
            LanguageStore store = LanguageStore.load(core.dataDirectory().resolve("languages"), problems);
            CoreSettings settings = CoreSettings.read(core.config().parse(), store.locales());
            problems.addAll(settings.problems());
            for (TranslationValidator.Problem problem : TranslationValidator.validate(store, Locales.FALLBACK, store.locales())) {
                problems.add("languages/" + problem);
            }
        } catch (Exception e) {
            problems.add("config.yml: " + e.getMessage());
        }
        problems.addAll(core.commands().loadSettings(core.dataDirectory().resolve("commands"), false));
        try {
            new YamlFile(core.dataDirectory().resolve("superadmins.yml")).parse();
        } catch (Exception e) {
            problems.add("superadmins.yml: " + e.getMessage());
        }
        try {
            new YamlFile(core.dataDirectory().resolve("features.yml")).parse();
        } catch (Exception e) {
            problems.add("features.yml: " + e.getMessage());
        }
        return problems;
    }

    public Result reload(Target target, String actor) {
        Map<String, String> before = takeSnapshot();
        List<String> problems = new ArrayList<>();
        List<String> restart = new ArrayList<>();
        boolean applied = switch (target) {
            case CONFIG -> reloadConfig(problems);
            case LANGUAGES -> reloadLanguages(problems);
            case COMMANDS -> reloadCommands(problems, restart);
            case PERMISSIONS -> reloadPermissions(problems);
            case FEATURES -> reloadFeatures(problems);
            case MODULES -> reloadModules(problems);
            case ALL -> reloadLanguages(problems) & reloadConfig(problems) & reloadPermissions(problems)
                    & reloadFeatures(problems) & reloadCommands(problems, restart) & reloadModules(problems);
        };
        if (applied) {
            snapshot = before;
        }
        lastReload = Instant.now();
        lastResult = new Result(applied, List.copyOf(problems), List.copyOf(restart));
        core.audit().log(LogCategory.SETTINGS, actor, "reload " + target, applied ? "applied" : "rejected: " + problems);
        return lastResult;
    }

    /**
     * Changes config.yml from inside the game. {@code change} is applied to a fresh read of the file; when that
     * adds a problem the file did not already have, nothing is saved and the new problems are returned.
     * Otherwise the file is saved, applied like {@code /sc reload config}, and the old file is kept so
     * {@code /sc reload rollback} can undo the change.
     */
    public Result changeConfig(String actor, String what, java.util.function.Consumer<YamlConfiguration> change) {
        Map<String, String> before = takeSnapshot();
        List<String> locales = core.messages().availableLocales();
        try {
            YamlConfiguration parsed = core.config().parse();
            List<String> existing = CoreSettings.read(parsed, locales).problems();
            change.accept(parsed);
            CoreSettings settings = CoreSettings.read(parsed, locales);
            List<String> added = new ArrayList<>(settings.problems());
            added.removeAll(existing);
            if (!added.isEmpty()) {
                core.audit().log(LogCategory.SETTINGS, actor, "change config " + what, "rejected: " + added);
                return new Result(false, List.copyOf(added), List.of());
            }
            YamlConfiguration previous = core.config().yaml();
            core.config().replace(parsed);
            try {
                core.config().save();
            } catch (IOException e) {
                core.config().replace(previous);
                throw e;
            }
            CoreBootstrap.applySettings(core, settings);
            snapshot = before;
            core.audit().log(LogCategory.SETTINGS, actor, "change config " + what, "applied");
            return new Result(true, List.of(), List.of());
        } catch (Exception e) {
            return new Result(false, List.of("config.yml: " + e.getMessage()), List.of());
        }
    }

    public List<String> module(String id, String actor) {
        List<String> problems = core.modules().reload(id);
        core.audit().log(LogCategory.SETTINGS, actor, "reload module " + id, problems.toString());
        return problems;
    }

    /** Restores the core files as they were before the last successful reload, then reloads them. */
    public Result rollback(String actor) {
        if (snapshot.isEmpty()) {
            return new Result(false, List.of("nothing to roll back"), List.of());
        }
        List<String> problems = new ArrayList<>();
        for (Map.Entry<String, String> entry : snapshot.entrySet()) {
            Path file = core.dataDirectory().resolve(entry.getKey());
            try {
                Files.writeString(file, entry.getValue(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                problems.add(entry.getKey() + ": " + e.getMessage());
            }
        }
        snapshot = Map.of();
        Result result = reload(Target.ALL, actor);
        snapshot = Map.of();
        problems.addAll(result.problems());
        core.audit().log(LogCategory.SETTINGS, actor, "reload rollback", problems.toString());
        return new Result(result.applied(), problems, result.restartRequired());
    }

    private Map<String, String> takeSnapshot() {
        Map<String, String> files = new LinkedHashMap<>();
        for (String name : SNAPSHOT_FILES) {
            Path file = core.dataDirectory().resolve(name);
            try {
                if (Files.isRegularFile(file)) {
                    files.put(name, Files.readString(file, StandardCharsets.UTF_8));
                }
            } catch (IOException ignored) {
                // a file that cannot be read cannot be restored either
            }
        }
        return files;
    }

    private boolean reloadConfig(List<String> problems) {
        try {
            YamlConfiguration parsed = core.config().parse();
            CoreSettings settings = CoreSettings.read(parsed, core.messages().availableLocales());
            problems.addAll(settings.problems());
            core.config().replace(parsed);
            CoreBootstrap.applySettings(core, settings);
            return true;
        } catch (Exception e) {
            problems.add("config.yml: " + e.getMessage());
            return false;
        }
    }

    private boolean reloadLanguages(List<String> problems) {
        try {
            List<String> loadProblems = new ArrayList<>();
            LanguageStore store = LanguageStore.load(core.dataDirectory().resolve("languages"), loadProblems);
            problems.addAll(loadProblems);
            if (store.messages(Locales.FALLBACK).isEmpty()) {
                problems.add("languages/" + Locales.FALLBACK + " is missing; keeping the loaded languages");
                return false;
            }
            CoreSettings settings = CoreSettings.read(core.config().yaml(), store.locales());
            core.messages().apply(store, settings.defaultLocale(), settings.forcedLocale(),
                    settings.detectClientLocale(), settings.styles());
            return true;
        } catch (IOException e) {
            problems.add("languages: " + e.getMessage());
            return false;
        }
    }

    private boolean reloadCommands(List<String> problems, List<String> restart) {
        List<String> found = core.commands().loadSettings(core.dataDirectory().resolve("commands"), false);
        if (found.stream().anyMatch(p -> p.startsWith("Command label"))) {
            problems.addAll(found);
            return false;
        }
        problems.addAll(core.commands().loadSettings(core.dataDirectory().resolve("commands"), true));
        for (String id : core.commands().pendingLabelChanges()) {
            restart.add("command " + id + " labels");
        }
        core.commands().refreshClients();
        return true;
    }

    private boolean reloadPermissions(List<String> problems) {
        try {
            YamlConfiguration parsed = new YamlFile(core.dataDirectory().resolve("superadmins.yml")).parse();
            problems.addAll(core.superAdmins().apply(parsed));
            core.commands().refreshClients();
            return true;
        } catch (Exception e) {
            problems.add("superadmins.yml: " + e.getMessage());
            return false;
        }
    }

    private boolean reloadFeatures(List<String> problems) {
        try {
            YamlFile file = new YamlFile(core.dataDirectory().resolve("features.yml"));
            YamlConfiguration parsed = file.parse();
            List<String> disabled = parsed.getStringList("disabled");
            for (String id : disabled) {
                if (!core.features().exists(id)) {
                    problems.add("features.yml: unknown feature '" + id + "'");
                }
            }
            core.features().setDisabled(disabled);
            core.commands().refreshClients();
            return true;
        } catch (Exception e) {
            problems.add("features.yml: " + e.getMessage());
            return false;
        }
    }

    private boolean reloadModules(List<String> problems) {
        try {
            core.modules().loadStateFile(new YamlFile(core.dataDirectory().resolve("modules.yml")));
        } catch (Exception e) {
            problems.add("modules.yml: " + e.getMessage());
            return false;
        }
        for (String id : core.modules().enableOrder()) {
            boolean wanted = core.modules().wantsEnabled(id);
            if (wanted && !core.modules().isEnabled(id)) {
                core.modules().enable(id);
            } else if (!wanted && core.modules().isEnabled(id)) {
                core.modules().disable(id);
            } else if (core.modules().isEnabled(id)) {
                problems.addAll(core.modules().reload(id));
            }
        }
        core.commands().refreshClients();
        return true;
    }
}
