package team.korscripterdev.smpcore.localization;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The language of a player who is still connecting, which the pause screen menu is built for. */
class MessagesLocaleTest {

    @Test
    void choiceThenClientThenServerLanguage() throws Exception {
        LanguageStore store = TranslationFilesTest.bundled(new ArrayList<>());
        Messages messages = new Messages(Logger.getLogger("test"), store);
        messages.apply(store, "en_us", "", true, Map.of());
        UUID player = UUID.randomUUID();

        assertEquals("ko_kr", messages.localeOf(player, "ko_kr"));
        assertEquals("ja_jp", messages.localeOf(player, "JA_JP"));
        assertEquals("en_us", messages.localeOf(player, "xx_yy"));
        assertEquals("en_us", messages.localeOf(player, null));

        messages.setChosenLocale(player, "de_de");
        assertEquals("de_de", messages.localeOf(player, "ko_kr"));

        messages.apply(store, "fr_fr", "", false, Map.of());
        assertEquals("fr_fr", messages.localeOf(UUID.randomUUID(), "ko_kr"));

        messages.apply(store, "en_us", "es_es", true, Map.of());
        assertEquals("es_es", messages.localeOf(player, "ko_kr"));
    }

    @Test
    void tellsListenersAboutChoicesAndSettings() throws Exception {
        LanguageStore store = TranslationFilesTest.bundled(new ArrayList<>());
        Messages messages = new Messages(Logger.getLogger("test"), store);
        List<UUID> heard = new ArrayList<>();
        messages.onLocaleChange(heard::add);
        UUID player = UUID.randomUUID();
        messages.setChosenLocale(player, "ko_kr");
        messages.setChosenLocale(player, "");
        messages.apply(store, "en_us", "", true, Map.of());
        assertEquals(java.util.Arrays.asList(player, player, null), heard);
    }
}
