package team.korscripterdev.smpcore.feature.economy;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.ServicePriority;
import team.korscripterdev.smpcore.api.economy.Currency;
import team.korscripterdev.smpcore.api.economy.Economy;
import team.korscripterdev.smpcore.command.SubcommandRouter;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.dialog.MainMenu;
import team.korscripterdev.smpcore.module.Declarations;
import team.korscripterdev.smpcore.module.ModuleContext;
import team.korscripterdev.smpcore.module.SmpModule;
import team.korscripterdev.smpcore.placeholder.AsyncValues;
import team.korscripterdev.smpcore.placeholder.PlaceholderNumbers;
import team.korscripterdev.smpcore.placeholder.PlaceholderRegistry;
import team.korscripterdev.smpcore.storage.Migration;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * SMPCore's built-in economy: multiple currencies, balances, transfers with optional fees, rankings and a
 * transaction log. Amounts are whole minor units, never floating point.
 */
public final class EconomyModule implements SmpModule {

    public static final String ID = "economy";
    private static final String P = EconomyCommands.P;

    private final SMPCore core;
    private volatile EconomyService service;
    private volatile EconomySettings settings;
    private Runnable vaultDisconnect;

    public EconomyModule(SMPCore core) {
        this.core = core;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public List<Migration> migrations() {
        return EconomyStore.MIGRATIONS;
    }

    EconomyService service() {
        return service;
    }

    EconomySettings settings() {
        return settings;
    }

    @Override
    public void declare(Declarations d) {
        EconomyCommands commands = new EconomyCommands(core, this);
        d.command("balance", "bal").feature("balance").permission(P + "balance").usage("[{player}] [{currency}]")
                .handler(commands::balance).suggest(call -> call.size() <= 1 && call.has(P + "balance.others")
                        ? List.copyOf(core.players().names()) : commands.suggestCurrencies());
        d.command("transfer", "pay").feature("transfer").permission(P + "transfer").playerOnly()
                .usage("{player} {amount} [{currency}]").handler(commands::transfer)
                .suggest(call -> call.size() <= 1 ? List.copyOf(core.players().names())
                        : call.size() == 3 ? commands.suggestCurrencies() : List.of());
        d.command("balancetop", "baltop").feature("top").permission(P + "top").usage("[{currency}] [{page}]")
                .handler(commands::top).suggest(call -> commands.suggestCurrencies());
        d.command("transactions", "txs").feature("history").permission(P + "history").usage("[{player}] [{page}]")
                .handler(commands::history).suggest(call -> call.size() <= 1 && call.has(P + "history.others")
                        ? List.copyOf(core.players().names()) : List.of());
        d.command("currencies", "curs").feature("currencies").permission(P + "currencies").handler(commands::currencies);
        SubcommandRouter admin = new SubcommandRouter()
                .route("vault", List.of("v"), P + "admin.vault", "", call -> vaultStatus(call), call -> List.of())
                .route("give", List.of("add"), P + "admin.give", "{player} {amount} [{currency}]", call -> commands.admin("give", call), call -> List.of())
                .route("take", List.of("remove"), P + "admin.take", "{player} {amount} [{currency}]", call -> commands.admin("take", call), call -> List.of())
                .route("set", List.of(), P + "admin.set", "{player} {amount} [{currency}]", call -> commands.admin("set", call), call -> List.of())
                .route("reset", List.of(), P + "admin.set", "{player} [{currency}]", call -> commands.admin("reset", call), call -> List.of());
        d.command("economy", "eco").feature("admin-give").permission(P + "admin").usage("give|take|set|reset {player} {amount}")
                .handler(call -> {
                    call.requireSize(1);
                    admin.execute(call);
                })
                .suggest(call -> call.size() <= 1 ? admin.suggest(call)
                        : call.size() == 2 ? List.copyOf(core.players().names())
                        : call.size() == 4 || call.size() == 3 && call.arg(0).equalsIgnoreCase("reset")
                        ? commands.suggestCurrencies() : List.of());

        d.feature("balance").permission(P + "balance").command("balance");
        d.feature("balance-others").permission(P + "balance.others").command("balance");
        d.feature("transfer").permission(P + "transfer").command("transfer").setting("transfer.minimum");
        d.feature("transfer-offline").command("transfer").setting("transfer.allow-offline-targets");
        d.feature("transfer-fee").command("transfer").setting("transfer.fee-percent").unitTested();
        d.feature("transfer-confirm").command("transfer").gui("dialog:confirm").setting("transfer.confirm-above");
        d.feature("transfer-notify").command("transfer");
        d.feature("top").permission(P + "top").command("balancetop").setting("balance-top.page-size");
        d.feature("top-total").permission(P + "top").command("balancetop");
        d.feature("history").permission(P + "history").command("transactions");
        d.feature("history-others").permission(P + "history.others").command("transactions");
        d.feature("currencies").permission(P + "currencies").command("currencies").setting("currencies");
        d.feature("multi-currency").setting("currencies").unitTested();
        d.feature("starting-balance").setting("currencies.<id>.starting-balance");
        d.feature("max-balance").setting("currencies.<id>.max-balance").unitTested();
        d.feature("exact-amounts").setting("currencies.<id>.decimals").unitTested();
        d.feature("amount-shorthand").unitTested();
        d.feature("atomic-transfers").unitTested();
        d.feature("transaction-log").setting("logging.categories");
        d.feature("admin-give").permission(P + "admin.give").command("economy");
        d.feature("admin-take").permission(P + "admin.take").command("economy");
        d.feature("admin-set").permission(P + "admin.set").command("economy");
        d.feature("admin-reset").permission(P + "admin.set").command("economy");
        d.feature("menu-entry").permission(P + "balance").gui("dialog:menu");
        d.feature("api").integration("team.korscripterdev.smpcore.api.economy.Economy");
        d.feature("vault-provider").integration("Vault").setting("vault.policy");
        d.feature("vault-policy").integration("Vault").setting("vault.policy").unitTested();
        d.feature("vault-currency").integration("Vault").setting("vault.currency");
        d.feature("vault-safe-rounding").integration("Vault").unitTested();
        d.feature("vault-late-start").integration("Vault");
        d.feature("placeholder-balance").integration("PlaceholderAPI");
        d.feature("placeholder-balance-raw").integration("PlaceholderAPI");
        d.feature("placeholder-balance-short").integration("PlaceholderAPI");
        d.feature("placeholder-currency").integration("PlaceholderAPI");
        d.feature("placeholder-currency-symbol").integration("PlaceholderAPI");
        d.feature("placeholder-total").integration("PlaceholderAPI");
        d.feature("placeholder-top-name").integration("PlaceholderAPI");
        d.feature("placeholder-top-balance").integration("PlaceholderAPI");
        d.feature("vault-status").permission(P + "admin.vault").command("economy").integration("Vault");

        d.permission(P + "balance", PermissionDefault.TRUE, "balance");
        d.permission(P + "balance.others", PermissionDefault.OP, "balance-others");
        d.permission(P + "transfer", PermissionDefault.TRUE, "transfer");
        d.permission(P + "top", PermissionDefault.TRUE, "top");
        d.permission(P + "history", PermissionDefault.TRUE, "history");
        d.permission(P + "history.others", PermissionDefault.OP, "history-others");
        d.permission(P + "currencies", PermissionDefault.TRUE, "currencies");
        d.permission(P + "admin", PermissionDefault.OP, "admin-give");
        d.permission(P + "admin.give", PermissionDefault.OP, "admin-give");
        d.permission(P + "admin.take", PermissionDefault.OP, "admin-take");
        d.permission(P + "admin.set", PermissionDefault.OP, "admin-set");
        d.permission(P + "admin.vault", PermissionDefault.OP, "vault-status");
    }

    @Override
    public void enable(ModuleContext context) {
        settings = EconomySettings.read(context.settings());
        service = new EconomyService(core.database(), core.audit(), settings.currencies(), settings.defaultCurrency());
        context.provide(Economy.class, service);
        core.mainMenu().add(new MainMenu.Entry("balance", MainMenu.Section.PLAYER, 100, ID + ".menu-entry", P + "balance",
                p -> core.messages().render(p, "economy.menu"), p -> Component.empty(), p -> {
                    Currency currency = service.defaultCurrency();
                    service.balance(p.getUniqueId(), currency).thenAccept(balance -> core.sync(() -> core.dialogs().notice(p,
                            core.messages().render(p, "economy.menu"),
                            List.of(core.messages().render(p, "economy.balance", Placeholder.unparsed("player", p.getName()),
                                    Placeholder.unparsed("amount", currency.format(balance)),
                                    Placeholder.unparsed("currency", currency.id()))))));
                }));
        context.onClose(() -> core.mainMenu().remove("balance"));
        registerPlaceholders(context);
        connectVault();
        context.listen(new Listener() {
            // Vault started or stopped after SMPCore, for example by a plugin manager
            @EventHandler
            public void onEnable(PluginEnableEvent event) {
                if (event.getPlugin().getName().equals("Vault")) {
                    connectVault();
                }
            }

            @EventHandler
            public void onDisable(PluginDisableEvent event) {
                if (event.getPlugin().getName().equals("Vault")) {
                    disconnectVault();
                }
            }
        });
        context.onClose(this::disconnectVault);
    }

    private record BalanceKey(UUID owner, String currency) {
    }

    /** The currency named by a placeholder argument, the default one when there is none, or null if unknown. */
    private Currency currencyArg(String argument) {
        return argument.isEmpty() ? service.defaultCurrency()
                : service.currency(argument.toLowerCase(Locale.ROOT)).orElse(null);
    }

    private void registerPlaceholders(ModuleContext context) {
        PlaceholderRegistry registry = core.placeholders();
        AsyncValues<BalanceKey, Long> balances = new AsyncValues<>(
                key -> service.currency(key.currency()).map(c -> service.balance(key.owner(), c))
                        .orElseGet(() -> CompletableFuture.completedFuture(null)),
                registry::refreshMillis);
        AsyncValues<String, List<EconomyStore.Ranked>> tops = new AsyncValues<>(
                id -> service.currency(id).map(c -> service.top(c, 0, 100))
                        .orElseGet(() -> CompletableFuture.completedFuture(List.of())),
                registry::refreshMillis);
        AsyncValues<String, Long> totals = new AsyncValues<>(
                id -> service.currency(id).map(service::total).orElseGet(() -> CompletableFuture.completedFuture(null)),
                registry::refreshMillis);

        balancePlaceholder(context, balances, "economy_balance", "placeholder-balance", Currency::format);
        balancePlaceholder(context, balances, "economy_balance_raw", "placeholder-balance-raw",
                (c, minor) -> PlaceholderNumbers.plain(minor, c.decimals()));
        balancePlaceholder(context, balances, "economy_balance_short", "placeholder-balance-short",
                (c, minor) -> c.symbol() + PlaceholderNumbers.compact(minor, c.decimals()));
        context.onClose(registry.register(new PlaceholderRegistry.Entry("economy_currency", ID, ID + ".placeholder-currency",
                "", false, (player, arg) -> service.defaultCurrency().id())));
        context.onClose(registry.register(new PlaceholderRegistry.Entry("economy_currency_symbol", ID,
                ID + ".placeholder-currency-symbol", "currency", false, (player, arg) -> {
            Currency c = currencyArg(arg);
            return c == null ? null : c.symbol();
        })));
        context.onClose(registry.register(new PlaceholderRegistry.Entry("economy_total", ID, ID + ".placeholder-total",
                "currency", false, (player, arg) -> {
            Currency c = currencyArg(arg);
            if (c == null) {
                return null;
            }
            Long total = totals.get(c.id());
            return total == null ? registry.loading(player) : c.format(total);
        })));
        topPlaceholder(context, tops, "economy_top_name", "placeholder-top-name",
                (c, ranked) -> core.players().nameOf(ranked.owner()));
        topPlaceholder(context, tops, "economy_top_balance", "placeholder-top-balance",
                (c, ranked) -> c.format(ranked.balance()));
    }

    private void balancePlaceholder(ModuleContext context, AsyncValues<BalanceKey, Long> balances, String name,
                                    String feature, java.util.function.BiFunction<Currency, Long, String> form) {
        PlaceholderRegistry registry = core.placeholders();
        context.onClose(registry.register(new PlaceholderRegistry.Entry(name, ID, ID + "." + feature, "currency", true,
                (player, arg) -> {
                    Currency c = currencyArg(arg);
                    if (c == null) {
                        return null;
                    }
                    Long minor = balances.get(new BalanceKey(player.getUniqueId(), c.id()));
                    return minor == null ? registry.loading(player) : form.apply(c, minor);
                })));
    }

    /** {@code <name>_<rank>} or {@code <name>_<rank>_<currency>}; empty past the last ranked player. */
    private void topPlaceholder(ModuleContext context, AsyncValues<String, List<EconomyStore.Ranked>> tops, String name,
                                String feature, java.util.function.BiFunction<Currency, EconomyStore.Ranked, String> form) {
        PlaceholderRegistry registry = core.placeholders();
        context.onClose(registry.register(new PlaceholderRegistry.Entry(name, ID, ID + "." + feature, "rank[_currency]",
                false, (player, arg) -> {
                    int cut = arg.indexOf('_');
                    String rankText = cut < 0 ? arg : arg.substring(0, cut);
                    Currency c = currencyArg(cut < 0 ? "" : arg.substring(cut + 1));
                    if (c == null || !rankText.matches("\\d{1,3}")) {
                        return null;
                    }
                    int rank = Integer.parseInt(rankText);
                    List<EconomyStore.Ranked> list = tops.get(c.id());
                    if (list == null) {
                        return registry.loading(player);
                    }
                    return rank < 1 || rank > list.size() ? "" : form.apply(c, list.get(rank - 1));
                })));
    }

    /** Offers SMPCore's economy through Vault as the policy says, replacing an earlier registration. */
    private synchronized void connectVault() {
        disconnectVault();
        Optional<ServicePriority> priority = settings.vaultPolicy().providerPriority();
        if (priority.isEmpty() || !Bukkit.getPluginManager().isPluginEnabled("Vault")) {
            return;
        }
        try {
            vaultDisconnect = VaultHook.register(core.plugin(), service, core.database(), core.players(),
                    () -> settings.vaultCurrency(), () -> new String[]{settings.vaultSingular(), settings.vaultPlural()},
                    priority.get());
        } catch (LinkageError | RuntimeException e) {
            core.logger().warning("Could not offer the economy to Vault: " + e);
        }
    }

    private synchronized void disconnectVault() {
        if (vaultDisconnect != null) {
            try {
                vaultDisconnect.run();
            } catch (LinkageError | RuntimeException ignored) {
                // Vault is already gone
            }
            vaultDisconnect = null;
        }
    }

    private void vaultStatus(team.korscripterdev.smpcore.command.CommandCall call) {
        call.reply("economy.vault.policy", Placeholder.unparsed("policy", settings.vaultPolicy().name()),
                Placeholder.unparsed("currency", settings.vaultCurrency().id()));
        if (!Bukkit.getPluginManager().isPluginEnabled("Vault")) {
            call.reply("economy.vault.missing");
            return;
        }
        String[] active = VaultHook.activeProvider();
        if (active == null) {
            call.reply("economy.vault.none");
        } else {
            call.reply("economy.vault.provider", Placeholder.unparsed("name", active[0]),
                    Placeholder.unparsed("plugin", active[1]), Placeholder.unparsed("priority", active[2]));
        }
    }

    @Override
    public void reload(ModuleContext context) {
        EconomySettings updated = EconomySettings.read(context.settings());
        for (Currency existing : settings.currencies().values()) {
            Currency now = updated.currencies().get(existing.id());
            if (now != null && now.decimals() != existing.decimals()) {
                throw new IllegalStateException("Changing the decimals of currency " + existing.id()
                        + " would change every stored balance; create a new currency instead");
            }
        }
        boolean policyChanged = updated.vaultPolicy() != settings.vaultPolicy();
        settings = updated;
        service.configure(updated.currencies(), updated.defaultCurrency());
        if (policyChanged) {
            connectVault();
        }
    }
}
