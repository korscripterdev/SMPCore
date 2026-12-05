package team.korscripterdev.smpcore;

import org.junit.jupiter.api.Test;
import team.korscripterdev.smpcore.command.CommandSettings;
import team.korscripterdev.smpcore.command.CommandSpec;
import team.korscripterdev.smpcore.localization.LanguageStore;
import team.korscripterdev.smpcore.localization.Locales;
import team.korscripterdev.smpcore.module.Declarations;
import team.korscripterdev.smpcore.module.SmpModule;
import team.korscripterdev.smpcore.registry.FeatureDefinition;
import team.korscripterdev.smpcore.registry.FeatureRegistry;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks the declarations of every module without a running server: unique ids and labels, valid
 * references between commands, permissions and features, and an English description for every feature.
 */
public class DeclarationsTest {

    public record Declared(List<FeatureDefinition> features, List<CommandSpec> commands, List<Declarations.PermissionDeclaration> permissions) {
    }

    public static Declared declareAll() {
        List<FeatureDefinition> features = new ArrayList<>();
        List<CommandSpec> commands = new ArrayList<>();
        List<Declarations.PermissionDeclaration> permissions = new ArrayList<>();
        for (SmpModule module : Modules.create(null, null)) {
            Declarations d = new Declarations(module.id());
            module.declare(d);
            features.addAll(d.builtFeatures());
            commands.addAll(d.builtCommands());
            permissions.addAll(d.permissions());
        }
        return new Declared(features, commands, permissions);
    }

    @Test
    void declarationsAreConsistent() throws Exception {
        Declared declared = declareAll();
        FeatureRegistry registry = new FeatureRegistry();
        declared.features().forEach(registry::register);
        List<String> problems = new ArrayList<>();

        Set<String> commandIds = new HashSet<>();
        Map<String, CommandSettings> settings = new HashMap<>();
        for (CommandSpec spec : declared.commands()) {
            if (!commandIds.add(spec.id())) {
                problems.add("duplicate command id " + spec.id());
            }
            if (!spec.feature().isEmpty() && !registry.exists(spec.feature())) {
                problems.add("command " + spec.id() + " refers to unknown feature " + spec.feature());
            }
            if (spec.shortName().isEmpty() || spec.shortName().equals(spec.name())) {
                problems.add("command " + spec.id() + " has no short form");
            }
            settings.put(spec.id(), CommandSettings.defaults(spec));
        }
        problems.addAll(team.korscripterdev.smpcore.command.CommandRegistryAccess.conflicts(settings));
        for (FeatureDefinition feature : declared.features()) {
            for (String command : feature.commands()) {
                if (!commandIds.contains(command)) {
                    problems.add("feature " + feature.id() + " refers to unknown command " + command);
                }
            }
        }
        for (Declarations.PermissionDeclaration permission : declared.permissions()) {
            if (!permission.feature().isEmpty() && !registry.exists(permission.feature())) {
                problems.add("permission " + permission.node() + " refers to unknown feature " + permission.feature());
            }
            if (!permission.node().startsWith("smpcore.")) {
                problems.add("permission " + permission.node() + " is outside the smpcore namespace");
            }
        }

        Path resources = Path.of(System.getProperty("smpcore.resources", "src/main/resources"));
        LanguageStore store = LanguageStore.load(resources.resolve("languages"), new ArrayList<>());
        for (FeatureDefinition feature : declared.features()) {
            if (store.find(Locales.FALLBACK, feature.translationKey()) == null) {
                problems.add("feature " + feature.id() + " has no description in " + Locales.FALLBACK);
            }
        }
        assertTrue(problems.isEmpty(), () -> String.join("\n", problems));
    }
}
