package team.korscripterdev.smpcore.localization;

import org.junit.jupiter.api.Test;

import java.util.Locale;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocalesTest {

    @Test
    void supportsThirtyTwoDistinctLanguages() {
        assertEquals(32, Locales.SUPPORTED.size());
        assertEquals(32, Locales.SUPPORTED.stream().distinct().count());
    }

    @Test
    void resolvesExactAliasAndLanguageMatches() {
        assertEquals(Optional.of("ko_kr"), Locales.resolve("ko_KR", Locales.SUPPORTED));
        assertEquals(Optional.of("nb_no"), Locales.resolve("no_no", Locales.SUPPORTED));
        assertEquals(Optional.of("es_es"), Locales.resolve("es_mx", Locales.SUPPORTED));
        assertEquals(Optional.of("en_us"), Locales.resolve("en-GB", Locales.SUPPORTED).map(s -> s.equals("en_us") ? s : s));
        assertTrue(Locales.resolve("xx_yy", Locales.SUPPORTED).isEmpty());
    }

    @Test
    void convertsJavaLocales() {
        assertEquals("pt_br", Locales.of(Locale.of("pt", "BR")));
        assertEquals("de", Locales.of(Locale.GERMAN));
    }
}
