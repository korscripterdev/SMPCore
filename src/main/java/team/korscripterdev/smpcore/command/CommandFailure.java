package team.korscripterdev.smpcore.command;

import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;

/**
 * An expected command outcome such as wrong usage or a missing target, reported to the sender by key.
 */
public final class CommandFailure extends Exception {

    private final String key;
    private final transient TagResolver[] resolvers;

    public CommandFailure(String key, TagResolver... resolvers) {
        super(key, null, false, false);
        this.key = key;
        this.resolvers = resolvers;
    }

    public String key() {
        return key;
    }

    public TagResolver[] resolvers() {
        return resolvers;
    }
}
