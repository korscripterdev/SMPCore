package team.korscripterdev.smpcore.api.economy;

/**
 * Outcome of a balance change. Balances are in minor units of the currency.
 */
public record EconomyResult(Status status, long balance, long otherBalance) {

    public enum Status { SUCCESS, INSUFFICIENT_FUNDS, LIMIT_EXCEEDED, INVALID_AMOUNT, UNKNOWN_CURRENCY }

    public boolean success() {
        return status == Status.SUCCESS;
    }

    public static EconomyResult of(Status status) {
        return new EconomyResult(status, 0, 0);
    }
}
