package team.korscripterdev.smpcore.placeholder;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Number forms for placeholders, where space is short (scoreboards) or other plugins read the value. */
public final class PlaceholderNumbers {

    private static final String[] SUFFIXES = {"", "k", "M", "B", "T", "Q"};

    private PlaceholderNumbers() {
    }

    /** Minor units as a plain decimal without grouping, such as {@code 1234.5} for 123450 with two decimals. */
    public static String plain(long minor, int decimals) {
        return BigDecimal.valueOf(minor).movePointLeft(decimals).stripTrailingZeros().toPlainString();
    }

    /**
     * A short form with at most one decimal and a suffix: {@code 999}, {@code 1.2k}, {@code 3.4M}. Rounds down,
     * so a balance never looks larger than it is.
     */
    public static String compact(long minor, int decimals) {
        BigDecimal value = BigDecimal.valueOf(minor).movePointLeft(decimals);
        boolean negative = value.signum() < 0;
        value = value.abs();
        int step = 0;
        while (step < SUFFIXES.length - 1 && value.compareTo(BigDecimal.valueOf(1000)) >= 0) {
            value = value.movePointLeft(3);
            step++;
        }
        int scale = step == 0 ? Math.min(decimals, 2) : 1;
        String text = value.setScale(scale, RoundingMode.DOWN).stripTrailingZeros().toPlainString();
        return (negative ? "-" : "") + text + SUFFIXES[step];
    }

    /** Kills per death with two decimals; kills alone when there are no deaths. */
    public static String ratio(int kills, int deaths) {
        if (deaths == 0) {
            return BigDecimal.valueOf(kills).setScale(2, RoundingMode.HALF_UP).toPlainString();
        }
        return BigDecimal.valueOf(kills).divide(BigDecimal.valueOf(deaths), 2, RoundingMode.HALF_UP).toPlainString();
    }
}
