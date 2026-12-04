package team.korscripterdev.smpcore.api.economy;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/**
 * A currency with a fixed number of decimal places. Amounts are always handled as whole minor units
 * (for two decimals, 1.25 is stored as 125) so no rounding errors can appear.
 */
public record Currency(String id, String symbol, int decimals, long startingBalance, long maxBalance) {

    public Currency {
        if (decimals < 0 || decimals > 4) {
            throw new IllegalArgumentException("decimals must be between 0 and 4");
        }
    }

    public long unit() {
        long unit = 1;
        for (int i = 0; i < decimals; i++) {
            unit *= 10;
        }
        return unit;
    }

    /**
     * Parses user input such as {@code 12}, {@code 12.5}, {@code 1,000} or {@code 2.5k}.
     *
     * @return minor units, or -1 when the text is not a valid positive amount for this currency
     */
    public long parse(String text) {
        if (text == null) {
            return -1;
        }
        String value = text.trim().toLowerCase(Locale.ROOT).replace(",", "").replace("_", "");
        BigDecimal multiplier = BigDecimal.ONE;
        if (value.endsWith("k")) {
            multiplier = BigDecimal.valueOf(1_000);
        } else if (value.endsWith("m")) {
            multiplier = BigDecimal.valueOf(1_000_000);
        } else if (value.endsWith("b")) {
            multiplier = BigDecimal.valueOf(1_000_000_000);
        }
        if (multiplier.compareTo(BigDecimal.ONE) != 0) {
            value = value.substring(0, value.length() - 1);
        }
        if (!value.matches("[0-9]{1,18}([.][0-9]{1,8})?")) {
            return -1;
        }
        BigDecimal amount = new BigDecimal(value).multiply(multiplier);
        if (amount.scale() > decimals && amount.stripTrailingZeros().scale() > decimals) {
            return -1;
        }
        try {
            long minor = amount.movePointRight(decimals).setScale(0, RoundingMode.UNNECESSARY).longValueExact();
            return minor > 0 ? minor : -1;
        } catch (ArithmeticException e) {
            return -1;
        }
    }

    /** Formats minor units with grouping, for example {@code $1,234.50}. */
    public String format(long minor) {
        BigDecimal amount = BigDecimal.valueOf(minor).movePointLeft(decimals).setScale(decimals, RoundingMode.UNNECESSARY);
        String plain = String.format(Locale.ROOT, "%,." + decimals + "f", amount);
        return symbol + plain;
    }
}
