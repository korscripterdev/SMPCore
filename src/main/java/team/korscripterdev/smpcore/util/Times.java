package team.korscripterdev.smpcore.util;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

public final class Times {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private Times() {
    }

    public static String date(long epochMillis) {
        return epochMillis <= 0 ? "-" : DATE.format(Instant.ofEpochMilli(epochMillis));
    }

    /** Formats seconds as {@code 12h 05m}. */
    public static String hours(long seconds) {
        long hours = seconds / 3600;
        long minutes = (seconds % 3600) / 60;
        return hours + "h " + (minutes < 10 ? "0" : "") + minutes + "m";
    }
}
