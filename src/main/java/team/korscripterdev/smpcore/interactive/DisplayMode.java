package team.korscripterdev.smpcore.interactive;

import java.util.Locale;
import java.util.Optional;

/**
 * How a player wants chat buttons shown. Every button has a typed command behind it, so TEXT loses no feature.
 */
public enum DisplayMode {
    /** Buttons with hover text. */
    FULL,
    /** Buttons without hover text and without optional extras such as search or menu links. */
    SIMPLE,
    /** No clickable buttons; the command to type is shown instead. */
    TEXT;

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Optional<DisplayMode> parse(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        for (DisplayMode mode : values()) {
            if (mode.id().equalsIgnoreCase(raw.trim())) {
                return Optional.of(mode);
            }
        }
        return Optional.empty();
    }
}
