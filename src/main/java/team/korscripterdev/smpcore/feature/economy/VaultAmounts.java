package team.korscripterdev.smpcore.feature.economy;

import team.korscripterdev.smpcore.api.economy.Currency;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Vault passes amounts as doubles; SMPCore keeps whole minor units. Amounts finer than the currency are rounded
 * so that rounding never creates money: deposits round down, withdrawals and checks round up.
 */
final class VaultAmounts {

    private VaultAmounts() {
    }

    /** Minor units for a deposit, or -1 when the amount is not a usable positive number. */
    static long deposit(double amount, Currency currency) {
        return toMinor(amount, currency, RoundingMode.DOWN);
    }

    /** Minor units for a withdrawal or a balance check, or -1 when the amount is not a usable positive number. */
    static long withdraw(double amount, Currency currency) {
        return toMinor(amount, currency, RoundingMode.UP);
    }

    static double toMajor(long minor, Currency currency) {
        return BigDecimal.valueOf(minor).movePointLeft(currency.decimals()).doubleValue();
    }

    /** For display, rounded to the nearest minor unit. */
    static long nearest(double amount, Currency currency) {
        if (Double.isNaN(amount) || Double.isInfinite(amount)) {
            return 0;
        }
        try {
            return BigDecimal.valueOf(amount).movePointRight(currency.decimals())
                    .setScale(0, RoundingMode.HALF_UP).longValueExact();
        } catch (ArithmeticException e) {
            return amount < 0 ? Long.MIN_VALUE : Long.MAX_VALUE;
        }
    }

    private static long toMinor(double amount, Currency currency, RoundingMode rounding) {
        if (Double.isNaN(amount) || Double.isInfinite(amount) || amount < 0) {
            return -1;
        }
        try {
            // valueOf uses the shortest decimal form of the double, so 0.1 stays 0.1
            return BigDecimal.valueOf(amount).movePointRight(currency.decimals()).setScale(0, rounding).longValueExact();
        } catch (ArithmeticException e) {
            return -1;
        }
    }
}
