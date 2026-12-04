package team.korscripterdev.smpcore.command;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * A command as declared by a module. Labels, permission and limits can be overridden in commands/<module>.yml.
 */
public record CommandSpec(
        String id,
        String module,
        String feature,
        String name,
        String shortName,
        List<String> aliases,
        String permission,
        boolean playerOnly,
        String usage,
        CommandHandler handler,
        Suggester suggester) {

    public CommandSpec {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(handler, "handler");
        aliases = List.copyOf(aliases);
    }

    public static Builder builder(String module, String name, String shortName) {
        return new Builder(module, name, shortName);
    }

    public static final class Builder {
        private final String module;
        private final String name;
        private final String shortName;
        private String id;
        private String feature = "";
        private final List<String> aliases = new ArrayList<>();
        private String permission = "";
        private boolean playerOnly;
        private String usage = "";
        private CommandHandler handler;
        private Suggester suggester = Suggester.NONE;

        private Builder(String module, String name, String shortName) {
            this.module = module;
            this.name = name.toLowerCase(Locale.ROOT);
            this.shortName = shortName.toLowerCase(Locale.ROOT);
            this.id = this.name;
        }

        public Builder id(String id) {
            this.id = id;
            return this;
        }

        public Builder feature(String feature) {
            this.feature = feature;
            return this;
        }

        public Builder alias(String... more) {
            for (String alias : more) {
                aliases.add(alias.toLowerCase(Locale.ROOT));
            }
            return this;
        }

        public Builder permission(String permission) {
            this.permission = permission;
            return this;
        }

        public Builder playerOnly() {
            this.playerOnly = true;
            return this;
        }

        /** Argument syntax such as {@code "{player} [{amount}]"}; {@code {x}} is replaced by the translated {@code arg.x}. */
        public Builder usage(String usage) {
            this.usage = usage;
            return this;
        }

        public Builder handler(CommandHandler handler) {
            this.handler = handler;
            return this;
        }

        public Builder suggest(Suggester suggester) {
            this.suggester = suggester;
            return this;
        }

        public Builder router(SubcommandRouter router) {
            this.handler = router;
            this.suggester = router;
            return this;
        }

        public CommandSpec build() {
            return new CommandSpec(id, module, feature, name, shortName, aliases, permission, playerOnly, usage, handler, suggester);
        }
    }
}
