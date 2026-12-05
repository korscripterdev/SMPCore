package team.korscripterdev.smpcore.feature.economy;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import team.korscripterdev.smpcore.api.economy.Currency;
import team.korscripterdev.smpcore.api.economy.EconomyResult;
import team.korscripterdev.smpcore.command.CommandCall;
import team.korscripterdev.smpcore.command.CommandFailure;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.interactive.Button;
import team.korscripterdev.smpcore.interactive.ButtonRole;
import team.korscripterdev.smpcore.interactive.Interactions;
import team.korscripterdev.smpcore.interactive.PageView;
import team.korscripterdev.smpcore.player.KnownPlayer;
import team.korscripterdev.smpcore.util.Times;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

final class EconomyCommands {

    static final String P = "smpcore.economy.";
    private static final int HISTORY_PAGE = 8;
    private static final String M = EconomyModule.ID;

    private final SMPCore core;
    private final EconomyModule module;

    EconomyCommands(SMPCore core, EconomyModule module) {
        this.core = core;
        this.module = module;
    }

    private EconomyService economy() {
        return module.service();
    }

    private Interactions ui() {
        return core.interactions();
    }

    private EconomySettings settings() {
        return module.settings();
    }

    private Currency currency(String id) throws CommandFailure {
        return economy().currency(id)
                .orElseThrow(() -> new CommandFailure("economy.unknown-currency", Placeholder.unparsed("currency", id))
                        .followUp(Button.run(ButtonRole.INFO, "interactive.button.currencies", "currencies")));
    }

    private long amount(CommandCall call, int index, Currency currency) throws CommandFailure {
        call.requireSize(index + 1);
        long amount = currency.parse(call.arg(index));
        if (amount <= 0) {
            throw new CommandFailure("economy.invalid-amount", Placeholder.unparsed("amount", call.arg(index)));
        }
        return amount;
    }

    private void reply(CommandSender sender, String key, TagResolver... resolvers) {
        core.sync(() -> core.messages().send(sender, key, resolvers));
    }

    void balance(CommandCall call) throws CommandFailure {
        UUID target;
        String name;
        Currency currency = economy().defaultCurrency();
        int next = 0;
        if (call.size() > 0 && economy().currency(call.arg(0)).isEmpty()) {
            call.require(P + "balance.others");
            KnownPlayer known = call.known(0);
            target = known.uuid();
            name = known.name();
            next = 1;
        } else {
            Player self = call.player();
            target = self.getUniqueId();
            name = self.getName();
        }
        if (call.size() > next) {
            currency = currency(call.arg(next));
        }
        Currency shown = currency;
        boolean self = call.sender() instanceof Player p && p.getUniqueId().equals(target);
        economy().balance(target, currency).thenAccept(balance -> reply(call.sender(),
                self ? "economy.balance" : "economy.balance-other",
                Placeholder.unparsed("player", name), Placeholder.unparsed("amount", shown.format(balance)),
                Placeholder.unparsed("currency", shown.id())));
    }

    void transfer(CommandCall call) throws CommandFailure {
        Player sender = call.player();
        call.requireSize(2);
        KnownPlayer target = call.known(0);
        if (target.uuid().equals(sender.getUniqueId())) {
            throw new CommandFailure("economy.self");
        }
        if (!settings().offlineTransfers() && Bukkit.getPlayer(target.uuid()) == null) {
            throw new CommandFailure("player.not-online", Placeholder.unparsed("player", target.name()));
        }
        Currency currency = call.size() > 2 ? currency(call.arg(2)) : economy().defaultCurrency();
        long amount = amount(call, 1, currency);
        long minimum = currency.equals(economy().defaultCurrency()) ? settings().minimumTransfer() : 1;
        if (amount < minimum) {
            throw new CommandFailure("economy.below-minimum", Placeholder.unparsed("amount", currency.format(minimum)));
        }
        long fee = settings().fee(amount);
        long confirmAbove = settings().confirmAbove();
        if (confirmAbove > 0 && amount >= confirmAbove && currency.equals(economy().defaultCurrency())) {
            core.dialogs().confirm(sender, core.messages().render(sender, "economy.confirm-title"),
                    List.of(core.messages().render(sender, "economy.confirm-body",
                            Placeholder.unparsed("player", target.name()), Placeholder.unparsed("amount", currency.format(amount)),
                            Placeholder.unparsed("fee", currency.format(fee)))),
                    p -> {
                        if (core.permissions().has(p, P + "transfer")) {
                            send(p, target, currency, amount, fee);
                        }
                    });
            return;
        }
        send(sender, target, currency, amount, fee);
    }

    private void send(Player sender, KnownPlayer target, Currency currency, long amount, long fee) {
        economy().transfer(sender.getUniqueId(), target.uuid(), currency, amount, fee, "transfer").thenAccept(result -> {
            TagResolver[] values = {Placeholder.unparsed("player", target.name()), Placeholder.unparsed("amount", currency.format(amount)),
                    Placeholder.unparsed("fee", currency.format(fee)), Placeholder.unparsed("balance", currency.format(result.balance()))};
            switch (result.status()) {
                case SUCCESS -> {
                    reply(sender, fee > 0 ? "economy.sent-fee" : "economy.sent", values);
                    core.sync(() -> {
                        Player receiver = Bukkit.getPlayer(target.uuid());
                        if (receiver != null) {
                            core.messages().send(receiver, "economy.received", Placeholder.unparsed("player", sender.getName()),
                                    Placeholder.unparsed("amount", currency.format(amount)));
                        }
                    });
                }
                case INSUFFICIENT_FUNDS -> core.sync(() -> {
                    core.messages().send(sender, "economy.insufficient", values);
                    ui().sendRow(sender, M,
                            Button.run(ButtonRole.INFO, "interactive.button.balance", "balance", currency.id()),
                            Button.run(ButtonRole.INFO, "interactive.button.transactions", "transactions").optional());
                });
                case LIMIT_EXCEEDED -> reply(sender, "economy.limit", values);
                default -> reply(sender, "economy.invalid-amount", Placeholder.unparsed("amount", currency.format(amount)));
            }
        });
    }

    void top(CommandCall call) throws CommandFailure {
        Currency currency = economy().defaultCurrency();
        int page = 1;
        for (String arg : call.args()) {
            if (arg.matches("\\d{1,4}")) {
                page = Math.max(1, Integer.parseInt(arg));
            } else {
                currency = currency(arg);
            }
        }
        int size = settings().topPageSize();
        int offset = (page - 1) * size;
        Currency shown = currency;
        int shownPage = page;
        economy().total(currency).thenCombine(economy().top(currency, offset, size + 1), (total, fetched) -> {
            boolean more = fetched.size() > size;
            List<EconomyStore.Ranked> rows = fetched.subList(0, Math.min(size, fetched.size()));
            List<TagResolver[]> lines = new ArrayList<>();
            for (int i = 0; i < rows.size(); i++) {
                EconomyStore.Ranked row = rows.get(i);
                lines.add(new TagResolver[]{Placeholder.unparsed("rank", String.valueOf(offset + i + 1)),
                        Placeholder.unparsed("player", core.players().nameOf(row.owner())),
                        Placeholder.unparsed("amount", shown.format(row.balance()))});
            }
            core.sync(() -> {
                core.messages().send(call.sender(), "economy.top-header", Placeholder.unparsed("currency", shown.id()),
                        Placeholder.unparsed("page", String.valueOf(shownPage)), Placeholder.unparsed("total", shown.format(total)));
                if (lines.isEmpty()) {
                    core.messages().send(call.sender(), "economy.top-empty");
                }
                lines.forEach(values -> core.messages().send(call.sender(), "economy.top-entry", values));
                PageView view = PageView.open(shownPage, size, more);
                if (view.hasPrevious() || view.hasNext()) {
                    core.interactions().sendPageBar(call.sender(), M, view, "balancetop",
                            p -> new String[]{shown.id(), String.valueOf(p)}, null);
                }
            });
            return null;
        });
    }

    void history(CommandCall call) throws CommandFailure {
        UUID target;
        int index = 0;
        if (call.size() > 0 && !call.arg(0).matches("\\d{1,4}")) {
            call.require(P + "history.others");
            target = call.known(0).uuid();
            index = 1;
        } else {
            target = call.player().getUniqueId();
        }
        int page = call.size() > index ? call.integer(index, 1, 9999) : 1;
        String other = index == 1 ? call.arg(0) : null;
        economy().history(target, (page - 1) * HISTORY_PAGE, HISTORY_PAGE + 1).thenAccept(fetched -> core.sync(() -> {
            PageView view = PageView.open(page, HISTORY_PAGE, fetched.size() > HISTORY_PAGE);
            List<EconomyStore.Transaction> rows = fetched.subList(0, Math.min(HISTORY_PAGE, fetched.size()));
            core.messages().send(call.sender(), "economy.history-header", Placeholder.unparsed("player", core.players().nameOf(target)),
                    Placeholder.unparsed("page", String.valueOf(page)));
            if (rows.isEmpty()) {
                core.messages().send(call.sender(), "economy.history-empty");
            }
            for (EconomyStore.Transaction tx : rows) {
                Currency currency = economy().currency(tx.currency()).orElse(economy().defaultCurrency());
                boolean outgoing = target.toString().equals(tx.source());
                String counterpart = outgoing ? tx.target() : tx.source();
                core.messages().send(call.sender(), outgoing ? "economy.history-out" : "economy.history-in",
                        Placeholder.unparsed("time", Times.date(tx.time())),
                        Placeholder.unparsed("type", tx.type()),
                        Placeholder.unparsed("amount", currency.format(Math.abs(tx.amount()))),
                        Placeholder.unparsed("player", counterpart == null ? "-" : core.players().nameOf(UUID.fromString(counterpart))));
            }
            if (view.hasPrevious() || view.hasNext()) {
                core.interactions().sendPageBar(call.sender(), M, view, "transactions",
                        p -> other == null ? new String[]{String.valueOf(p)} : new String[]{other, String.valueOf(p)}, null);
            }
        }));
    }

    void currencies(CommandCall call) {
        for (Currency currency : economy().currencies()) {
            call.reply("economy.currency-entry", Placeholder.unparsed("currency", currency.id()),
                    Placeholder.unparsed("example", currency.format(currency.unit() * 1234)),
                    Placeholder.unparsed("decimals", String.valueOf(currency.decimals())));
        }
    }

    /**
     * One of the {@code /economy} admin actions. The router has already taken the action word off, so the
     * player comes first, then the amount (except for reset), then the optional currency.
     */
    void admin(String action, CommandCall call) throws CommandFailure {
        call.requireSize(1);
        KnownPlayer target = call.known(0);
        int currencyAt = action.equals("reset") ? 1 : 2;
        Currency currency = call.size() > currencyAt ? currency(call.arg(currencyAt)) : economy().defaultCurrency();
        String actor = call.sender().getName();
        TagResolver player = Placeholder.unparsed("player", target.name());
        switch (action) {
            case "give" -> {
                call.require(P + "admin.give");
                call.requireSize(2);
                long amount = amount(call, 1, currency);
                if (!ui().confirmed(call, M, "economy.confirm-give", player, Placeholder.unparsed("amount", currency.format(amount)))) {
                    return;
                }
                economy().deposit(target.uuid(), currency, amount, actor, "admin give").thenAccept(r -> adminResult(call.sender(), r,
                        "economy.admin-given", player, Placeholder.unparsed("amount", currency.format(amount)),
                        Placeholder.unparsed("balance", currency.format(r.balance()))));
            }
            case "take" -> {
                call.require(P + "admin.take");
                call.requireSize(2);
                long amount = amount(call, 1, currency);
                if (!ui().confirmed(call, M, "economy.confirm-take", player, Placeholder.unparsed("amount", currency.format(amount)))) {
                    return;
                }
                economy().withdraw(target.uuid(), currency, amount, actor, "admin take").thenAccept(r -> adminResult(call.sender(), r,
                        "economy.admin-taken", player, Placeholder.unparsed("amount", currency.format(amount)),
                        Placeholder.unparsed("balance", currency.format(r.balance()))));
            }
            case "set" -> {
                call.require(P + "admin.set");
                call.requireSize(2);
                long amount = call.arg(1).equals("0") ? 0 : amount(call, 1, currency);
                if (!ui().confirmed(call, M, "economy.confirm-set", player, Placeholder.unparsed("amount", currency.format(amount)))) {
                    return;
                }
                economy().set(target.uuid(), currency, amount, actor).thenAccept(r -> adminResult(call.sender(), r,
                        "economy.admin-set", player, Placeholder.unparsed("amount", currency.format(amount)),
                        Placeholder.unparsed("balance", currency.format(r.otherBalance()))));
            }
            case "reset" -> {
                call.require(P + "admin.set");
                if (!ui().confirmed(call, M, "economy.confirm-reset", player,
                        Placeholder.unparsed("amount", currency.format(currency.startingBalance())))) {
                    return;
                }
                economy().set(target.uuid(), currency, currency.startingBalance(), actor).thenAccept(r -> adminResult(call.sender(), r,
                        "economy.admin-set", player, Placeholder.unparsed("amount", currency.format(currency.startingBalance())),
                        Placeholder.unparsed("balance", currency.format(r.otherBalance()))));
            }
            default -> throw call.usage();
        }
    }

    private void adminResult(CommandSender sender, EconomyResult result, String successKey, TagResolver... values) {
        switch (result.status()) {
            case SUCCESS -> reply(sender, successKey, values);
            case INSUFFICIENT_FUNDS -> reply(sender, "economy.admin-insufficient", values);
            case LIMIT_EXCEEDED -> reply(sender, "economy.limit", values);
            default -> reply(sender, "economy.invalid-amount", Placeholder.unparsed("amount", "?"));
        }
    }

    List<String> suggestCurrencies() {
        return economy().currencies().stream().map(Currency::id).toList();
    }
}
