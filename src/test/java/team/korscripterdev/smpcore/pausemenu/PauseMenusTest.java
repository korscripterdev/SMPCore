package team.korscripterdev.smpcore.pausemenu;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PauseMenusTest {

    @Test
    void remindsOncePerChangeOnlyWhenTheMenuIsOutOfDate() {
        Set<String> shown = Set.of("homes", "admin");
        Set<String> lostAdmin = Set.of("homes");
        assertFalse(PauseMenus.staleNotice(shown, shown, Set.of()));
        assertTrue(PauseMenus.staleNotice(shown, lostAdmin, Set.of()));
        assertFalse(PauseMenus.staleNotice(shown, lostAdmin, lostAdmin));
        assertTrue(PauseMenus.staleNotice(shown, Set.of("homes", "mail", "admin"), lostAdmin));
        assertFalse(PauseMenus.staleNotice(shown, shown, lostAdmin));
    }
}
