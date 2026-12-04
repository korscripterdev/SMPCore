package team.korscripterdev.smpcore.interactive;

import java.util.Locale;

/**
 * What a chat button does, which decides its colour: config.yml interactive.colors.&lt;role&gt;.
 */
public enum ButtonRole {
    /** Accept, confirm, move, finish. */
    POSITIVE("green"),
    /** Deny, delete, block. */
    NEGATIVE("red"),
    /** View, details, help. */
    INFO("aqua"),
    /** Actions that need care: warnings, rollbacks, retries. */
    WARNING("yellow"),
    /** A button that cannot be used right now. */
    DISABLED("gray");

    private final String defaultStyle;

    ButtonRole(String defaultStyle) {
        this.defaultStyle = defaultStyle;
    }

    public String defaultStyle() {
        return defaultStyle;
    }

    public String configKey() {
        return name().toLowerCase(Locale.ROOT);
    }
}
