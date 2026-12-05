package team.korscripterdev.smpcore.feature.economy;

import org.bukkit.configuration.ConfigurationSection;
import team.korscripterdev.smpcore.api.economy.Currency;
import team.korscripterdev.smpcore.configuration.SettingsReader;
import team.korscripterdev.smpcore.integration.IntegrationPolicy;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

record EconomySettings(Map<String, Currency> currencies, Currency defaultCurrency, long minimumTransfer,
                       int feeBasisPoints, long confirmAbove, int topPageSize, boolean offlineTransfers,
                       IntegrationPolicy vaultPolicy, Currency vaultCurrency, String vaultSingular, String vaultPlural) {

    private static final long DEFAULT_MAX = 1_000_000_000_000L;

    static EconomySettings read(SettingsReader reader) {
        Map<String, Currency> currencies = new LinkedHashMap<>();
        ConfigurationSection section = reader.section() == null ? null : reader.section().getConfigurationSection("currencies");
        if (section != null) {
            for (String id : section.getKeys(false)) {
                SettingsReader c = reader.child("currencies." + id);
                int decimals = c.integer("decimals", 2, 0, 4);
                Currency probe = new Currency(id, "", decimals, 0, Long.MAX_VALUE);
                long starting = amount(c, probe, "starting-balance", 0);
                long max = amount(c, probe, "max-balance", DEFAULT_MAX * probe.unit());
                currencies.put(id.toLowerCase(Locale.ROOT),
                        new Currency(id.toLowerCase(Locale.ROOT), c.string("symbol", ""), decimals, starting, max));
            }
        }
        if (currencies.isEmpty()) {
            reader.problems().add("economy: no currencies configured, using a default 'coins' currency");
            currencies.put("coins", new Currency("coins", "$", 2, 10_000, DEFAULT_MAX * 100));
        }
        String defaultId = reader.string("default-currency", currencies.keySet().iterator().next()).toLowerCase(Locale.ROOT);
        Currency def = currencies.get(defaultId);
        if (def == null) {
            reader.problems().add("economy: default-currency '" + defaultId + "' does not exist");
            def = currencies.values().iterator().next();
        }
        double feePercent = reader.decimal("transfer.fee-percent", 0, 0, 50);
        String policyText = reader.string("vault.policy", "AUTO");
        IntegrationPolicy policy = IntegrationPolicy.parse(policyText).orElseGet(() -> {
            reader.problems().add("economy: vault.policy '" + policyText + "' is not one of AUTO, INTERNAL, EXTERNAL, "
                    + "PREFER_INTERNAL, PREFER_EXTERNAL, DISABLED");
            return IntegrationPolicy.AUTO;
        });
        String vaultId = reader.string("vault.currency", "").toLowerCase(Locale.ROOT);
        Currency vaultCurrency = vaultId.isBlank() ? def : currencies.get(vaultId);
        if (vaultCurrency == null) {
            reader.problems().add("economy: vault.currency '" + vaultId + "' does not exist");
            vaultCurrency = def;
        }
        String singular = reader.string("vault.name-singular", "");
        String plural = reader.string("vault.name-plural", "");
        return new EconomySettings(currencies, def,
                amount(reader, def, "transfer.minimum", 1),
                (int) Math.round(feePercent * 100),
                amount(reader, def, "transfer.confirm-above", 0),
                reader.integer("balance-top.page-size", 10, 3, 20),
                reader.bool("transfer.allow-offline-targets", true),
                policy, vaultCurrency,
                singular.isBlank() ? vaultCurrency.id() : singular,
                plural.isBlank() ? vaultCurrency.id() : plural);
    }

    /** Reads an amount written in major units (e.g. "12.50") and converts it to minor units. 0 is allowed. */
    private static long amount(SettingsReader reader, Currency currency, String path, long fallback) {
        if (!reader.has(path)) {
            return fallback;
        }
        String raw = reader.string(path, "");
        if (raw.trim().equals("0")) {
            return 0;
        }
        long parsed = currency.parse(raw);
        if (parsed < 0) {
            reader.problems().add("economy: " + path + " '" + raw + "' is not a valid amount");
            return fallback;
        }
        return parsed;
    }

    long fee(long amount) {
        if (feeBasisPoints == 0) {
            return 0;
        }
        try {
            long scaled = Math.multiplyExact(amount, (long) feeBasisPoints);
            return (scaled + 9_999) / 10_000;
        } catch (ArithmeticException e) {
            return amount / 10_000 * feeBasisPoints;
        }
    }
}
