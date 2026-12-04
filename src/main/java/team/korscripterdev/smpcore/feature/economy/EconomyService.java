package team.korscripterdev.smpcore.feature.economy;

import team.korscripterdev.smpcore.api.economy.Currency;
import team.korscripterdev.smpcore.api.economy.Economy;
import team.korscripterdev.smpcore.api.economy.EconomyResult;
import team.korscripterdev.smpcore.audit.AuditLog;
import team.korscripterdev.smpcore.audit.LogCategory;
import team.korscripterdev.smpcore.storage.Database;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

final class EconomyService implements Economy {

    private final Database database;
    private final AuditLog audit;
    private volatile Map<String, Currency> currencies;
    private volatile Currency defaultCurrency;

    EconomyService(Database database, AuditLog audit, Map<String, Currency> currencies, Currency defaultCurrency) {
        this.database = database;
        this.audit = audit;
        configure(currencies, defaultCurrency);
    }

    void configure(Map<String, Currency> currencies, Currency defaultCurrency) {
        this.currencies = Map.copyOf(currencies);
        this.defaultCurrency = defaultCurrency;
    }

    @Override
    public Collection<Currency> currencies() {
        return currencies.values().stream().sorted(java.util.Comparator.comparing(Currency::id)).toList();
    }

    @Override
    public Currency defaultCurrency() {
        return defaultCurrency;
    }

    @Override
    public Optional<Currency> currency(String id) {
        return Optional.ofNullable(currencies.get(id.toLowerCase(java.util.Locale.ROOT)));
    }

    @Override
    public CompletableFuture<Long> balance(UUID owner, Currency currency) {
        return database.query(c -> EconomyStore.balance(c, owner, currency.id(), currency.startingBalance()));
    }

    @Override
    public CompletableFuture<EconomyResult> deposit(UUID owner, Currency currency, long amount, String actor, String reason) {
        if (amount <= 0) {
            return CompletableFuture.completedFuture(EconomyResult.of(EconomyResult.Status.INVALID_AMOUNT));
        }
        return database.transaction(c -> {
            EconomyResult result = EconomyStore.change(c, owner, currency.id(), currency.startingBalance(), currency.maxBalance(), amount);
            if (result.success()) {
                EconomyStore.log(c, "deposit", null, owner, currency.id(), amount, 0, actor, reason);
            }
            return result;
        }).thenApply(result -> logged(result, actor, "deposit", owner + " " + currency.format(amount) + " " + reason));
    }

    @Override
    public CompletableFuture<EconomyResult> withdraw(UUID owner, Currency currency, long amount, String actor, String reason) {
        if (amount <= 0) {
            return CompletableFuture.completedFuture(EconomyResult.of(EconomyResult.Status.INVALID_AMOUNT));
        }
        return database.transaction(c -> {
            EconomyResult result = EconomyStore.change(c, owner, currency.id(), currency.startingBalance(), currency.maxBalance(), -amount);
            if (result.success()) {
                EconomyStore.log(c, "withdraw", owner, null, currency.id(), amount, 0, actor, reason);
            }
            return result;
        }).thenApply(result -> logged(result, actor, "withdraw", owner + " " + currency.format(amount) + " " + reason));
    }

    /** Sets an exact balance; used by administrators. The difference is recorded. */
    CompletableFuture<EconomyResult> set(UUID owner, Currency currency, long balance, String actor) {
        if (balance < 0 || balance > currency.maxBalance()) {
            return CompletableFuture.completedFuture(EconomyResult.of(EconomyResult.Status.INVALID_AMOUNT));
        }
        return database.transaction(c -> {
            long previous = EconomyStore.balance(c, owner, currency.id(), currency.startingBalance());
            EconomyStore.setBalance(c, owner, currency.id(), balance);
            EconomyStore.log(c, "set", null, owner, currency.id(), balance - previous, 0, actor, "set to " + balance);
            return new EconomyResult(EconomyResult.Status.SUCCESS, balance, previous);
        }).thenApply(result -> logged(result, actor, "set", owner + " " + currency.format(balance)));
    }

    @Override
    public CompletableFuture<EconomyResult> transfer(UUID from, UUID to, Currency currency, long amount, long fee, String reason) {
        if (amount <= 0 || fee < 0 || from.equals(to)) {
            return CompletableFuture.completedFuture(EconomyResult.of(EconomyResult.Status.INVALID_AMOUNT));
        }
        return database.transaction(c -> {
            long total;
            try {
                total = Math.addExact(amount, fee);
            } catch (ArithmeticException e) {
                return EconomyResult.of(EconomyResult.Status.INVALID_AMOUNT);
            }
            long sourceBalance = EconomyStore.balance(c, from, currency.id(), currency.startingBalance());
            if (sourceBalance < total) {
                return new EconomyResult(EconomyResult.Status.INSUFFICIENT_FUNDS, sourceBalance, 0);
            }
            long targetBalance = EconomyStore.balance(c, to, currency.id(), currency.startingBalance());
            if (targetBalance > currency.maxBalance() - amount) {
                return new EconomyResult(EconomyResult.Status.LIMIT_EXCEEDED, sourceBalance, targetBalance);
            }
            EconomyStore.setBalance(c, from, currency.id(), sourceBalance - total);
            EconomyStore.setBalance(c, to, currency.id(), targetBalance + amount);
            EconomyStore.log(c, "transfer", from, to, currency.id(), amount, fee, from.toString(), reason);
            return new EconomyResult(EconomyResult.Status.SUCCESS, sourceBalance - total, targetBalance + amount);
        }).thenApply(result -> logged(result, from.toString(), "transfer", from + " -> " + to + " " + currency.format(amount)
                + " fee " + currency.format(fee)));
    }

    CompletableFuture<List<EconomyStore.Ranked>> top(Currency currency, int offset, int limit) {
        return database.query(c -> EconomyStore.top(c, currency.id(), offset, limit));
    }

    CompletableFuture<Long> total(Currency currency) {
        return database.query(c -> EconomyStore.total(c, currency.id()));
    }

    CompletableFuture<List<EconomyStore.Transaction>> history(UUID owner, int offset, int limit) {
        return database.query(c -> EconomyStore.history(c, owner, offset, limit));
    }

    private EconomyResult logged(EconomyResult result, String actor, String action, String details) {
        if (result.success()) {
            audit.log(LogCategory.ECONOMY, actor, action, details);
        }
        return result;
    }
}
