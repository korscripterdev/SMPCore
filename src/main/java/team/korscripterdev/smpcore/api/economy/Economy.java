package team.korscripterdev.smpcore.api.economy;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * SMPCore's own economy. All changes are atomic and recorded in the transaction log.
 * Futures complete on the database thread; switch to the main thread before touching the world.
 */
public interface Economy {

    Collection<Currency> currencies();

    Currency defaultCurrency();

    Optional<Currency> currency(String id);

    CompletableFuture<Long> balance(UUID owner, Currency currency);

    CompletableFuture<EconomyResult> deposit(UUID owner, Currency currency, long amount, String actor, String reason);

    CompletableFuture<EconomyResult> withdraw(UUID owner, Currency currency, long amount, String actor, String reason);

    /** Moves money and an optional fee in one transaction; the fee is removed from circulation. */
    CompletableFuture<EconomyResult> transfer(UUID from, UUID to, Currency currency, long amount, long fee, String reason);
}
