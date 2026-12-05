package team.korscripterdev.smpcore.localization;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every supported language must have exactly the keys and placeholders of en_us and parse as MiniMessage.
 */
public class TranslationFilesTest {

    public static LanguageStore bundled(List<String> problems) throws Exception {
        Path resources = Path.of(System.getProperty("smpcore.resources", "src/main/resources"));
        return LanguageStore.load(resources.resolve("languages"), problems);
    }

    @Test
    void bundledLanguagesMatchReference() throws Exception {
        List<String> problems = new ArrayList<>();
        LanguageStore store = bundled(problems);
        assertTrue(problems.isEmpty(), () -> String.join("\n", problems));
        assertFalse(store.messages(Locales.FALLBACK).isEmpty());
        List<TranslationValidator.Problem> found = TranslationValidator.validate(store, Locales.FALLBACK, Locales.SUPPORTED);
        assertTrue(found.isEmpty(), () -> found.size() + " translation problems, first ones:\n"
                + String.join("\n", found.stream().limit(40).map(Object::toString).toList()));
    }
}
