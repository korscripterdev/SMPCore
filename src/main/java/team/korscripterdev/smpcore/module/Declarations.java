package team.korscripterdev.smpcore.module;

import org.bukkit.permissions.PermissionDefault;
import team.korscripterdev.smpcore.command.CommandSpec;
import team.korscripterdev.smpcore.registry.FeatureDefinition;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Collects what a module declares. Feature ids are prefixed with the module id automatically.
 */
public final class Declarations {

    public record PermissionDeclaration(String node, PermissionDefault def, String feature) {
    }

    private final String module;
    private final List<FeatureDefinition.Builder> features = new ArrayList<>();
    private final List<CommandSpec.Builder> commands = new ArrayList<>();
    private final Map<String, PermissionDeclaration> permissions = new LinkedHashMap<>();

    public Declarations(String module) {
        this.module = module;
    }

    public String module() {
        return module;
    }

    public FeatureDefinition.Builder feature(String suffix) {
        FeatureDefinition.Builder builder = FeatureDefinition.builder(module, module + "." + suffix);
        features.add(builder);
        return builder;
    }

    public CommandSpec.Builder command(String name, String shortName) {
        CommandSpec.Builder builder = CommandSpec.builder(module, name, shortName);
        commands.add(builder);
        return builder;
    }

    /** Declares a permission node. The feature's translated description is used as the permission description. */
    public void permission(String node, PermissionDefault def, String featureSuffix) {
        permissions.putIfAbsent(node, new PermissionDeclaration(node, def,
                featureSuffix == null || featureSuffix.isEmpty() ? "" : module + "." + featureSuffix));
    }

    public List<FeatureDefinition> builtFeatures() {
        return features.stream().map(FeatureDefinition.Builder::build).toList();
    }

    /** Command feature references are suffixes within this module, like feature ids. */
    public List<CommandSpec> builtCommands() {
        return commands.stream().map(CommandSpec.Builder::build).map(spec -> spec.feature().isEmpty() ? spec
                : new CommandSpec(spec.id(), spec.module(), module + "." + spec.feature(), spec.name(), spec.shortName(),
                spec.aliases(), spec.permission(), spec.playerOnly(), spec.usage(), spec.handler(), spec.suggester())).toList();
    }

    public List<PermissionDeclaration> permissions() {
        return List.copyOf(permissions.values());
    }
}
