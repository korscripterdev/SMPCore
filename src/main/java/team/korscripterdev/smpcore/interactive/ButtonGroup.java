package team.korscripterdev.smpcore.interactive;

import java.util.Locale;

/**
 * Kinds of buttons that config.yml can switch off on their own (interactive.show.&lt;group&gt;).
 */
public enum ButtonGroup {
    /** Accept, deny and block under requests. */
    REQUESTS,
    /** First, previous, next, last, search and sort under lists. */
    PAGINATION,
    /** Buttons that open a chest menu or dialog. */
    GUI_LINKS,
    /** Buttons that show more detail about a line. */
    DETAILS,
    /** Suggested next steps under errors. */
    FOLLOW_UPS,
    /** Anything else. */
    ACTIONS;

    public String configKey() {
        return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
}
