package team.korscripterdev.smpcore.feature.economy;

import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.OfflinePlayer;
import team.korscripterdev.smpcore.api.economy.Currency;
import team.korscripterdev.smpcore.api.economy.EconomyResult;
import team.korscripterdev.smpcore.player.PlayerLookup;
import team.korscripterdev.smpcore.storage.Database;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * SMPCore's economy offered to other plugins through Vault. Only loaded when Vault is installed.
 *
 * <p>Vault's methods return results right away, while SMPCore's economy works on its database thread, so each
 * call waits for its database work. That is a short wait on a local database; it is never cut off part way,
 * because a withdrawal reported as failed must not go through afterwards. Calls from the database thread itself
 * are refused instead of waiting forever. Accounts exist for every player without being created; banks are not
 * offered. World names are ignored: balances are the same everywhere.
 */
// Vault still requires its deprecated name-based methods to be implemented
@SuppressWarnings("deprecation")
final class VaultEconomyProvider implements Economy {

    private static final String ACTOR = "vault";

    private final EconomyService economy;
    private final Database database;
    private final PlayerLookup players;
    private final Supplier<Currency> currency;
    private final Supplier<String[]> names;

    /**
     * @param currency the currency Vault sees, read on every call so a reload applies
     * @param names    singular and plural currency name
     */
    VaultEconomyProvider(EconomyService economy, Database database, PlayerLookup players, Supplier<Currency> currency,
                         Supplier<String[]> names) {
        this.economy = economy;
        this.database = database;
        this.players = players;
        this.currency = currency;
        this.names = names;
    }

    private <T> T await(CompletableFuture<T> future) {
        return future.join();
    }

    private void checkThread() {
        if (database.isDatabaseThread()) {
            throw new IllegalStateException("The Vault economy cannot be used from SMPCore's database thread");
        }
    }

    private Optional<UUID> byName(String name) {
        return name == null ? Optional.empty() : players.byName(name).map(known -> known.uuid());
    }

    @Override
    public boolean isEnabled() {
        return true;
    }

    @Override
    public String getName() {
        return "SMPCore";
    }

    @Override
    public boolean hasBankSupport() {
        return false;
    }

    @Override
    public int fractionalDigits() {
        return currency.get().decimals();
    }

    @Override
    public String format(double amount) {
        Currency c = currency.get();
        return c.format(VaultAmounts.nearest(amount, c));
    }

    @Override
    public String currencyNamePlural() {
        return names.get()[1];
    }

    @Override
    public String currencyNameSingular() {
        return names.get()[0];
    }

    @Override
    public boolean hasAccount(String playerName) {
        return byName(playerName).isPresent();
    }

    @Override
    public boolean hasAccount(OfflinePlayer player) {
        return player != null;
    }

    @Override
    public boolean hasAccount(String playerName, String worldName) {
        return hasAccount(playerName);
    }

    @Override
    public boolean hasAccount(OfflinePlayer player, String worldName) {
        return hasAccount(player);
    }

    private double balance(UUID owner) {
        checkThread();
        Currency c = currency.get();
        return VaultAmounts.toMajor(await(economy.balance(owner, c)), c);
    }

    @Override
    public double getBalance(String playerName) {
        return byName(playerName).map(this::balance).orElse(0.0);
    }

    @Override
    public double getBalance(OfflinePlayer player) {
        return balance(player.getUniqueId());
    }

    @Override
    public double getBalance(String playerName, String world) {
        return getBalance(playerName);
    }

    @Override
    public double getBalance(OfflinePlayer player, String world) {
        return getBalance(player);
    }

    private boolean has(UUID owner, double amount) {
        checkThread();
        Currency c = currency.get();
        long needed = VaultAmounts.withdraw(amount, c);
        return needed >= 0 && await(economy.balance(owner, c)) >= needed;
    }

    @Override
    public boolean has(String playerName, double amount) {
        return byName(playerName).map(owner -> has(owner, amount)).orElse(false);
    }

    @Override
    public boolean has(OfflinePlayer player, double amount) {
        return has(player.getUniqueId(), amount);
    }

    @Override
    public boolean has(String playerName, String worldName, double amount) {
        return has(playerName, amount);
    }

    @Override
    public boolean has(OfflinePlayer player, String worldName, double amount) {
        return has(player, amount);
    }

    private EconomyResponse withdraw(UUID owner, double amount) {
        checkThread();
        Currency c = currency.get();
        long minor = VaultAmounts.withdraw(amount, c);
        if (minor < 0) {
            return failure(amount, owner, "Invalid amount");
        }
        if (minor == 0) {
            return success(0, owner);
        }
        return response(amount, await(economy.withdraw(owner, c, minor, ACTOR, "vault withdraw")), c);
    }

    private EconomyResponse deposit(UUID owner, double amount) {
        checkThread();
        Currency c = currency.get();
        long minor = VaultAmounts.deposit(amount, c);
        if (minor < 0) {
            return failure(amount, owner, "Invalid amount");
        }
        if (minor == 0) {
            return success(0, owner);
        }
        return response(amount, await(economy.deposit(owner, c, minor, ACTOR, "vault deposit")), c);
    }

    private EconomyResponse success(double amount, UUID owner) {
        return new EconomyResponse(amount, balance(owner), EconomyResponse.ResponseType.SUCCESS, null);
    }

    private EconomyResponse failure(double amount, UUID owner, String message) {
        return new EconomyResponse(amount, owner == null ? 0 : balance(owner), EconomyResponse.ResponseType.FAILURE, message);
    }

    private static EconomyResponse response(double amount, EconomyResult result, Currency c) {
        double balance = VaultAmounts.toMajor(result.balance(), c);
        if (result.success()) {
            return new EconomyResponse(amount, balance, EconomyResponse.ResponseType.SUCCESS, null);
        }
        String message = switch (result.status()) {
            case INSUFFICIENT_FUNDS -> "Insufficient funds";
            case LIMIT_EXCEEDED -> "Balance limit reached";
            case INVALID_AMOUNT -> "Invalid amount";
            case UNKNOWN_CURRENCY -> "Unknown currency";
            case SUCCESS -> null;
        };
        return new EconomyResponse(amount, balance, EconomyResponse.ResponseType.FAILURE, message);
    }

    @Override
    public EconomyResponse withdrawPlayer(String playerName, double amount) {
        return byName(playerName).map(owner -> withdraw(owner, amount))
                .orElseGet(() -> failure(amount, null, "Unknown player"));
    }

    @Override
    public EconomyResponse withdrawPlayer(OfflinePlayer player, double amount) {
        return withdraw(player.getUniqueId(), amount);
    }

    @Override
    public EconomyResponse withdrawPlayer(String playerName, String worldName, double amount) {
        return withdrawPlayer(playerName, amount);
    }

    @Override
    public EconomyResponse withdrawPlayer(OfflinePlayer player, String worldName, double amount) {
        return withdrawPlayer(player, amount);
    }

    @Override
    public EconomyResponse depositPlayer(String playerName, double amount) {
        return byName(playerName).map(owner -> deposit(owner, amount))
                .orElseGet(() -> failure(amount, null, "Unknown player"));
    }

    @Override
    public EconomyResponse depositPlayer(OfflinePlayer player, double amount) {
        return deposit(player.getUniqueId(), amount);
    }

    @Override
    public EconomyResponse depositPlayer(String playerName, String worldName, double amount) {
        return depositPlayer(playerName, amount);
    }

    @Override
    public EconomyResponse depositPlayer(OfflinePlayer player, String worldName, double amount) {
        return depositPlayer(player, amount);
    }

    private static EconomyResponse noBanks() {
        return new EconomyResponse(0, 0, EconomyResponse.ResponseType.NOT_IMPLEMENTED, "SMPCore has no banks");
    }

    @Override
    public EconomyResponse createBank(String name, String player) {
        return noBanks();
    }

    @Override
    public EconomyResponse createBank(String name, OfflinePlayer player) {
        return noBanks();
    }

    @Override
    public EconomyResponse deleteBank(String name) {
        return noBanks();
    }

    @Override
    public EconomyResponse bankBalance(String name) {
        return noBanks();
    }

    @Override
    public EconomyResponse bankHas(String name, double amount) {
        return noBanks();
    }

    @Override
    public EconomyResponse bankWithdraw(String name, double amount) {
        return noBanks();
    }

    @Override
    public EconomyResponse bankDeposit(String name, double amount) {
        return noBanks();
    }

    @Override
    public EconomyResponse isBankOwner(String name, String playerName) {
        return noBanks();
    }

    @Override
    public EconomyResponse isBankOwner(String name, OfflinePlayer player) {
        return noBanks();
    }

    @Override
    public EconomyResponse isBankMember(String name, String playerName) {
        return noBanks();
    }

    @Override
    public EconomyResponse isBankMember(String name, OfflinePlayer player) {
        return noBanks();
    }

    @Override
    public List<String> getBanks() {
        return List.of();
    }

    @Override
    public boolean createPlayerAccount(String playerName) {
        return hasAccount(playerName);
    }

    @Override
    public boolean createPlayerAccount(OfflinePlayer player) {
        return hasAccount(player);
    }

    @Override
    public boolean createPlayerAccount(String playerName, String worldName) {
        return createPlayerAccount(playerName);
    }

    @Override
    public boolean createPlayerAccount(OfflinePlayer player, String worldName) {
        return createPlayerAccount(player);
    }
}
