package team.korscripterdev.smpcore.localization;

import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.ParsingException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks every locale against the reference locale: missing and extra keys, empty values,
 * placeholders that differ from the reference, and MiniMessage that fails strict parsing.
 * Passing this check says nothing about translation quality.
 */
public final class TranslationValidator {

    /** Formatting tags that translators may use freely; every other tag is treated as a placeholder. */
    private static final Set<String> STYLE_TAGS = Set.of(
            "success", "error", "warn", "info", "accent", "muted", "highlight",
            "b", "bold", "i", "italic", "em", "u", "underlined", "st", "strikethrough", "obf", "obfuscated",
            "reset", "newline", "br", "gray", "grey", "white", "yellow", "gold", "red", "green", "aqua", "blue",
            "dark_gray", "dark_grey", "dark_red", "dark_green", "dark_aqua", "dark_blue", "dark_purple", "light_purple",
            "black", "color", "c", "colour", "gradient", "rainbow", "transition", "click", "hover", "key", "lang",
            "tr", "translate", "insertion", "font", "shadow", "pride");

    private static final Pattern TAG = Pattern.compile("<(?!/)([a-zA-Z0-9_#-]+)(?::[^>]*)?>");

    private TranslationValidator() {
    }

    public record Problem(String locale, String key, String message) {
        @Override
        public String toString() {
            return locale + " " + key + ": " + message;
        }
    }

    public static List<Problem> validate(LanguageStore store, String reference, List<String> locales) {
        List<Problem> problems = new ArrayList<>();
        Map<String, String> base = store.messages(reference);
        MiniMessage strict = MiniMessage.builder().strict(false).build();
        for (String locale : locales) {
            Map<String, String> messages = store.messages(locale);
            if (messages.isEmpty()) {
                problems.add(new Problem(locale, "*", "no translation files"));
                continue;
            }
            for (Map.Entry<String, String> entry : base.entrySet()) {
                String key = entry.getKey();
                String value = messages.get(key);
                if (value == null) {
                    problems.add(new Problem(locale, key, "missing"));
                    continue;
                }
                if (value.isBlank()) {
                    problems.add(new Problem(locale, key, "empty"));
                    continue;
                }
                Set<String> expected = placeholders(entry.getValue());
                Set<String> actual = placeholders(value);
                if (!expected.equals(actual)) {
                    problems.add(new Problem(locale, key, "placeholders " + actual + " differ from " + expected));
                }
                try {
                    strict.deserialize(value);
                } catch (ParsingException e) {
                    problems.add(new Problem(locale, key, "invalid MiniMessage: " + e.getMessage()));
                }
            }
            for (String key : messages.keySet()) {
                if (!base.containsKey(key)) {
                    problems.add(new Problem(locale, key, "not present in " + reference));
                }
            }
        }
        return problems;
    }

    public static Set<String> placeholders(String text) {
        Set<String> found = new TreeSet<>();
        Matcher matcher = TAG.matcher(text);
        while (matcher.find()) {
            String name = matcher.group(1).toLowerCase(java.util.Locale.ROOT);
            if (!STYLE_TAGS.contains(name) && !name.startsWith("#")) {
                found.add(name);
            }
        }
        return found;
    }
}
