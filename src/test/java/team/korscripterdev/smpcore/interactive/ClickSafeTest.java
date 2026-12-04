package team.korscripterdev.smpcore.interactive;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClickSafeTest {

    @Test
    void acceptsNamesNumbersAndOtherScripts() {
        assertTrue(ClickSafe.argument("Steve_01"));
        assertTrue(ClickSafe.argument(".BedrockName"));
        assertTrue(ClickSafe.argument("집"));
        assertTrue(ClickSafe.argument("12"));
        assertTrue(ClickSafe.arguments("give", "Steve", "10.5"));
    }

    @Test
    void rejectsAnythingThatCouldChangeTheCommand() {
        assertFalse(ClickSafe.argument(null));
        assertFalse(ClickSafe.argument(""));
        assertFalse(ClickSafe.argument("a b"));
        assertFalse(ClickSafe.argument("/op me"));
        assertFalse(ClickSafe.argument("x\nop"));
        assertFalse(ClickSafe.argument("<red>"));
        assertFalse(ClickSafe.argument("\"quoted\""));
        assertFalse(ClickSafe.argument("a".repeat(49)));
        assertFalse(ClickSafe.arguments("ok", "not ok"));
    }
}
