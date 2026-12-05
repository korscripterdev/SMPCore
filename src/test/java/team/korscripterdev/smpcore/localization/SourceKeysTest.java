package team.korscripterdev.smpcore.localization;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every message key written as a literal in the source exists in en_us, so a button or reply never shows a raw key.
 * Literals that are permissions or config paths are recognised by what comes right before them and skipped.
 */
class SourceKeysTest {

    private static final Pattern LITERAL = Pattern.compile("\"((?:interactive|tpa|friends|chat|admin|economy|home|mail|killlog|teleport|welcome|combat|menu|command|player)\\.[a-z0-9-]+(?:\\.[a-z0-9-]+)*)\"");
    private static final Pattern NOT_A_MESSAGE = Pattern.compile(
            "(\\+\\s*|setting\\(|bool\\(|string\\(|strings\\(|duration\\(|integer\\(|decimal\\(|longValue\\(|enumValue\\(|has\\(|require\\()$");

    /** Teleport permission nodes listed on their own, as in {@code List.of("admin.here", ...)}. */
    private static final Set<String> PERMISSION_SUFFIXES = Set.of("admin.here", "admin.to", "admin.audit", "admin.debug", "admin.manage");

    @Test
    void everyKeyUsedInCodeExists() throws Exception {
        LanguageStore store = TranslationFilesTest.bundled(new ArrayList<>());
        Set<String> features = new java.util.HashSet<>();
        team.korscripterdev.smpcore.DeclarationsTest.declareAll().features().forEach(f -> features.add(f.id()));
        Set<String> missing = new TreeSet<>();
        Path sources = Path.of(System.getProperty("smpcore.sources", "src/main/java"));
        try (Stream<Path> files = Files.walk(sources)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                check(file, store, features, missing);
            }
        }
        assertTrue(missing.isEmpty(), () -> "Keys used in code but missing from en_us:\n" + String.join("\n", missing));
    }

    /** The button settings dialog builds its label keys from the setting names, which the scan above cannot see. */
    @Test
    void everyButtonSettingHasADialogLabel() throws Exception {
        LanguageStore store = TranslationFilesTest.bundled(new ArrayList<>());
        Set<String> missing = new TreeSet<>();
        for (String key : team.korscripterdev.smpcore.interactive.InteractiveConfig.keys().keySet()) {
            if (key.equals("disabled-modules")) {
                continue; // one switch per module, labelled by admin.buttons.field.module
            }
            String label = "admin.buttons.field." + key.replace('.', '-');
            if (store.find(Locales.FALLBACK, label) == null) {
                missing.add(label);
            }
        }
        for (String page : List.of("general", "groups", "look", "modules", "reset")) {
            for (String key : List.of("admin.buttons.page-" + page, "admin.buttons.page-" + page + "-hover")) {
                if (store.find(Locales.FALLBACK, key) == null) {
                    missing.add(key);
                }
            }
        }
        assertTrue(missing.isEmpty(), () -> "Missing dialog labels:\n" + String.join("\n", missing));
    }

    private static void check(Path file, LanguageStore store, Set<String> features, Set<String> missing) throws IOException {
        String source = Files.readString(file, StandardCharsets.UTF_8);
        Matcher matcher = LITERAL.matcher(source);
        while (matcher.find()) {
            String before = source.substring(Math.max(0, matcher.start() - 20), matcher.start());
            String key = matcher.group(1);
            if (NOT_A_MESSAGE.matcher(before).find() || PERMISSION_SUFFIXES.contains(key) || features.contains(key) || store.find(Locales.FALLBACK, key) != null || isSection(store, key)) {
                continue;
            }
            missing.add(key + "  (" + file.getFileName() + ")");
        }
    }

    private static boolean isSection(LanguageStore store, String key) {
        List<String> keys = List.copyOf(store.messages(Locales.FALLBACK).keySet());
        return keys.stream().anyMatch(k -> k.startsWith(key + "."));
    }
}
