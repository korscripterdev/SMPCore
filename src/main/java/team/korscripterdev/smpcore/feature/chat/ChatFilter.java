package team.korscripterdev.smpcore.feature.chat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Text checks for chat messages that do not need a server: blocked words, caps and duplicate detection.
 */
final class ChatFilter {

    private final Pattern blocked;

    ChatFilter(List<String> words) {
        List<String> cleaned = words.stream().map(String::trim).filter(w -> !w.isEmpty()).toList();
        this.blocked = cleaned.isEmpty() ? null : Pattern.compile(cleaned.stream().map(Pattern::quote)
                .collect(Collectors.joining("|", "(?iu)(?<![\\p{L}\\p{N}])(", ")(?![\\p{L}\\p{N}])")));
    }

    boolean active() {
        return blocked != null;
    }

    boolean containsBlocked(String text) {
        return blocked != null && blocked.matcher(text).find();
    }

    /** Replaces each blocked word with asterisks of the same length. */
    Component censor(Component message) {
        if (blocked == null) {
            return message;
        }
        return message.replaceText(TextReplacementConfig.builder().match(blocked)
                .replacement((match, builder) -> builder.content("*".repeat(match.group().length()))).build());
    }

    String censor(String text) {
        return blocked == null ? text : blocked.matcher(text).replaceAll(m -> "*".repeat(m.group().length()));
    }

    /** True when the text has at least {@code minLength} letters and more than {@code percent}% of them are upper case. */
    static boolean tooManyCaps(String text, int percent, int minLength) {
        if (percent >= 100) {
            return false;
        }
        int letters = 0;
        int upper = 0;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            if (Character.isLetter(cp)) {
                letters++;
                if (Character.isUpperCase(cp)) {
                    upper++;
                }
            }
            i += Character.charCount(cp);
        }
        return letters >= minLength && upper * 100 > letters * percent;
    }

    /** Normalised form used to detect repeated messages: case, spaces and trailing punctuation are ignored. */
    static String normalise(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("[\\s\\p{Punct}]+", "");
    }

    /** True when {@code name} appears in {@code text} as a whole word, ignoring case. */
    static boolean mentions(String text, String name) {
        return mentionPattern(name).matcher(text).find();
    }

    static Pattern mentionPattern(String name) {
        return Pattern.compile("(?i)(?<![A-Za-z0-9_])@?" + Pattern.quote(name) + "(?![A-Za-z0-9_])");
    }
}
