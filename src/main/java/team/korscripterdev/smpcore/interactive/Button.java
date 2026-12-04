package team.korscripterdev.smpcore.interactive;

import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * A chat button. It only describes the button; {@link Interactions} decides per viewer whether and how it is
 * shown. A button that runs a command is shown only to players who may use that command, and a click runs the
 * command through the command registry, so permission, cooldown, world and combat checks all happen again.
 */
public final class Button {

    enum Kind { RUN, SUGGEST, COPY, CALLBACK }

    private static final TagResolver[] NONE = new TagResolver[0];

    final Kind kind;
    final ButtonRole role;
    final String labelKey;
    TagResolver[] labelResolvers = NONE;
    String hoverKey;
    TagResolver[] hoverResolvers = NONE;
    final String commandId;
    final String[] args;
    final String text;
    final Consumer<Player> callback;
    ButtonGroup group = ButtonGroup.ACTIONS;
    boolean groupSet;
    String permission = "";
    boolean visible = true;
    boolean enabled = true;
    String disabledKey;
    boolean once;
    Duration lifetime;
    Predicate<Player> guard;
    String typedId;
    String[] typedArgs;
    boolean optional;

    private Button(Kind kind, ButtonRole role, String labelKey, String commandId, String[] args, String text,
                   Consumer<Player> callback) {
        this.kind = kind;
        this.role = Objects.requireNonNull(role, "role");
        this.labelKey = Objects.requireNonNull(labelKey, "labelKey");
        this.commandId = commandId;
        this.args = args == null ? new String[0] : args.clone();
        this.text = text;
        this.callback = callback;
    }

    /** Runs one of SMPCore's commands, by command id, with these arguments. */
    public static Button run(ButtonRole role, String labelKey, String commandId, String... args) {
        return new Button(Kind.RUN, role, labelKey, commandId, args, null, null);
    }

    /** Puts the command, by command id, into the player's chat box so they can finish typing it. */
    public static Button suggest(ButtonRole role, String labelKey, String commandId, String... args) {
        return new Button(Kind.SUGGEST, role, labelKey, commandId, args, null, null);
    }

    /** Copies text to the clipboard. */
    public static Button copy(ButtonRole role, String labelKey, String text) {
        return new Button(Kind.COPY, role, labelKey, null, null, text, null);
    }

    /** Runs code on the server, for example to open a chest menu or dialog. */
    public static Button open(ButtonRole role, String labelKey, Consumer<Player> action) {
        return new Button(Kind.CALLBACK, role, labelKey, null, null, null, Objects.requireNonNull(action, "action"));
    }

    public Button label(TagResolver... resolvers) {
        this.labelResolvers = resolvers.clone();
        return this;
    }

    public Button hover(String key, TagResolver... resolvers) {
        this.hoverKey = key;
        this.hoverResolvers = resolvers.clone();
        return this;
    }

    public Button group(ButtonGroup group) {
        this.group = group;
        this.groupSet = true;
        return this;
    }

    /** Shown only to players with this permission; the click checks it again. */
    public Button permission(String permission) {
        this.permission = permission == null ? "" : permission;
        return this;
    }

    /** Left out entirely when false. */
    public Button showIf(boolean condition) {
        this.visible = this.visible && condition;
        return this;
    }

    /** Shown greyed out and unclickable when false, with the hover text from {@code reasonKey}. */
    public Button enabledIf(boolean condition, String reasonKey) {
        if (!condition) {
            this.enabled = false;
            this.disabledKey = reasonKey;
        }
        return this;
    }

    /** Works for one click only. */
    public Button once() {
        this.once = true;
        return this;
    }

    /** Stops working after this long. Defaults to interactive.action-lifetime for one-time and guarded buttons. */
    public Button expires(Duration lifetime) {
        this.lifetime = lifetime;
        return this;
    }

    /**
     * Checked on the server at click time, before anything runs. When it fails the player is told the button is no
     * longer valid. Use it to tie a button to one request, so an old button cannot act on a newer one.
     */
    public Button guard(Predicate<Player> guard) {
        this.guard = guard;
        return this;
    }

    /** The command a player can type instead, shown in text mode and on Bedrock. Run and suggest buttons have one already. */
    public Button typed(String commandId, String... args) {
        this.typedId = commandId;
        this.typedArgs = args.clone();
        return this;
    }

    /** Left out in simple mode. */
    public Button optional() {
        this.optional = true;
        return this;
    }

    public ButtonRole role() {
        return role;
    }

    public boolean enabled() {
        return enabled;
    }

    String typedCommandId() {
        return typedId != null ? typedId : (kind == Kind.RUN || kind == Kind.SUGGEST ? commandId : null);
    }

    String[] typedArguments() {
        return typedId != null ? typedArgs : args;
    }

    /** Whether a click must go through a server-side callback rather than a plain command. */
    boolean needsCallback() {
        return kind == Kind.CALLBACK || once || guard != null || lifetime != null || !ClickSafe.arguments(args);
    }
}
