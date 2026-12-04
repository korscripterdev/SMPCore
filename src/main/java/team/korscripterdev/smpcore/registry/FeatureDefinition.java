package team.korscripterdev.smpcore.registry;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * One independently usable behaviour. Translation key for the description is {@code feature.<id>}.
 */
public record FeatureDefinition(
        String id,
        String module,
        String permission,
        List<String> commands,
        String gui,
        List<String> settings,
        String integration,
        String since,
        Verification verification) {

    private static final Pattern ID = Pattern.compile("[a-z0-9]+(?:[.-][a-z0-9]+)*");

    public FeatureDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(module, "module");
        if (!ID.matcher(id).matches()) {
            throw new IllegalArgumentException("Invalid feature id: " + id);
        }
        if (!id.startsWith(module + ".")) {
            throw new IllegalArgumentException("Feature " + id + " must start with its module id " + module);
        }
        commands = List.copyOf(commands);
        settings = List.copyOf(settings);
    }

    public String translationKey() {
        return "feature." + id;
    }

    public static Builder builder(String module, String id) {
        return new Builder(module, id);
    }

    public static final class Builder {
        private final String module;
        private final String id;
        private String permission = "";
        private final List<String> commands = new ArrayList<>();
        private String gui = "";
        private final List<String> settings = new ArrayList<>();
        private String integration = "";
        private String since = "0.1.0";
        private Verification verification = Verification.UNTESTED;

        private Builder(String module, String id) {
            this.module = module;
            this.id = id;
        }

        public Builder permission(String permission) {
            this.permission = permission;
            return this;
        }

        public Builder command(String commandId) {
            commands.add(commandId);
            return this;
        }

        public Builder gui(String gui) {
            this.gui = gui;
            return this;
        }

        public Builder setting(String path) {
            settings.add(path);
            return this;
        }

        public Builder integration(String integration) {
            this.integration = integration;
            return this;
        }

        public Builder since(String since) {
            this.since = since;
            return this;
        }

        public Builder unitTested() {
            this.verification = Verification.UNIT_TESTED;
            return this;
        }

        public FeatureDefinition build() {
            return new FeatureDefinition(id, module, permission, commands, gui, settings, integration, since, verification);
        }
    }
}
