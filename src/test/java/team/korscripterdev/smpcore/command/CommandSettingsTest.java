package team.korscripterdev.smpcore.command;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommandSettingsTest {

    private static CommandSettings settings(boolean enabled, String name, String shortName, String... aliases) {
        return new CommandSettings(enabled, name, shortName, List.of(aliases), "", true, Duration.ZERO, Set.of(), true);
    }

    @Test
    void detectsLabelConflictsBetweenEnabledCommands() {
        List<String> problems = CommandRegistry.conflicts(Map.of(
                "home", settings(true, "home", "h"),
                "help", settings(true, "helpme", "h")));
        assertEquals(1, problems.size());
        assertTrue(problems.getFirst().contains("/h"));
    }

    @Test
    void ignoresDisabledCommands() {
        assertTrue(CommandRegistry.conflicts(Map.of(
                "home", settings(true, "home", "h"),
                "help", settings(false, "helpme", "h"))).isEmpty());
    }

    @Test
    void labelsAreUniqueAndOrdered() {
        assertEquals(List.of("teleportrequest", "tpa", "tpask"), settings(true, "teleportrequest", "tpa", "tpask", "tpa").labels());
    }

    @Test
    void splitsArguments() {
        assertEquals(0, CommandRegistry.split("   ").length);
        assertEquals(3, CommandRegistry.split(" a  b c ").length);
    }
}
