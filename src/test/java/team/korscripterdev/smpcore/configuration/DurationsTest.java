package team.korscripterdev.smpcore.configuration;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class DurationsTest {

    @Test
    void parsesUnitsAndPlainSeconds() {
        assertEquals(Duration.ofSeconds(90), Durations.parse("90"));
        assertEquals(Duration.ofMinutes(90), Durations.parse("1h30m"));
        assertEquals(Duration.ofDays(14), Durations.parse("2w"));
        assertEquals(Duration.ofMillis(500), Durations.parse("500ms"));
    }

    @Test
    void rejectsGarbage() {
        assertNull(Durations.parse("ten minutes"));
        assertNull(Durations.parse("5x"));
        assertNull(Durations.parse(""));
    }

    @Test
    void formatsAndRoundsUp() {
        assertEquals("1h30m", Durations.format(Duration.ofMinutes(90)));
        assertEquals(1, Durations.ceilSeconds(Duration.ofMillis(200)));
        assertEquals(0, Durations.ceilSeconds(Duration.ZERO));
    }
}
