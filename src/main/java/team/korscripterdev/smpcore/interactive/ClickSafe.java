package team.korscripterdev.smpcore.interactive;

import java.util.regex.Pattern;

/**
 * Decides whether a value may be written into a click command. Values that fail are never put in a command
 * string: the button then runs through a server-side callback that passes the value as a separate argument.
 */
public final class ClickSafe {

    /** Letters and digits of any script, plus a few punctuation marks that cannot start or break a command. */
    private static final Pattern ARGUMENT = Pattern.compile("[\\p{L}\\p{N}_.:#*+-]{1,48}");

    private ClickSafe() {
    }

    public static boolean argument(String value) {
        return value != null && ARGUMENT.matcher(value).matches();
    }

    public static boolean arguments(String... values) {
        for (String value : values) {
            if (!argument(value)) {
                return false;
            }
        }
        return true;
    }
}
