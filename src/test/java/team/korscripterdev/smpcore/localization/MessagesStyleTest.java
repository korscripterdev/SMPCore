package team.korscripterdev.smpcore.localization;

import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MessagesStyleTest {

    @Test
    void parsesColourAndDecorations() {
        Style style = Messages.parseStyle("#55FF55 bold");
        assertEquals(TextColor.color(0x55FF55), style.color());
        assertTrue(style.hasDecoration(TextDecoration.BOLD));
        assertEquals(NamedTextColor.GRAY, Messages.parseStyle("gray").color());
    }

    @Test
    void placeholdersIgnoreStyleTags() {
        assertEquals(java.util.Set.of("player", "amount"),
                TranslationValidator.placeholders("<success><bold><player></bold> paid <amount></success>"));
    }
}
