package team.korscripterdev.smpcore.command;

import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import team.korscripterdev.smpcore.interactive.Button;

import java.util.List;

/**
 * An expected command outcome such as wrong usage or a missing target, reported to the sender by key.
 */
public final class CommandFailure extends Exception {

    private final String key;
    private final transient TagResolver[] resolvers;
    private transient List<Button> followUps = List.of();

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

    /** Buttons for the likely next step, shown under the message, for example a home list under "no such home". */
    public CommandFailure followUp(Button... buttons) {
        this.followUps = List.of(buttons);
        return this;
    }

    public List<Button> followUps() {
        return followUps;
    }
}
