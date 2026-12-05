package team.korscripterdev.smpcore.feature.guild;

import io.papermc.paper.registry.data.dialog.ActionButton;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import team.korscripterdev.smpcore.api.economy.Currency;
import team.korscripterdev.smpcore.api.economy.Economy;
import team.korscripterdev.smpcore.api.teleport.Teleports;
import team.korscripterdev.smpcore.audit.LogCategory;
import team.korscripterdev.smpcore.command.CommandCall;
import team.korscripterdev.smpcore.command.CommandFailure;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.gui.Heads;
import team.korscripterdev.smpcore.gui.PagedMenu;
import team.korscripterdev.smpcore.interactive.Button;
import team.korscripterdev.smpcore.interactive.ButtonGroup;
import team.korscripterdev.smpcore.interactive.ButtonRole;
import team.korscripterdev.smpcore.interactive.Interactions;
import team.korscripterdev.smpcore.player.KnownPlayer;
import team.korscripterdev.smpcore.util.Times;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

final class GuildCommands {

    static final String P = "smpcore.guild.";
    private static final String M = GuildModule.ID;
    private static final int PAGE_SIZE = 10;

    private final SMPCore core;
    private final GuildModule module;
    private final GuildService service;

    GuildCommands(SMPCore core, GuildModule module, GuildService service) {
        this.core = core;
        this.module = module;
        this.service = service;
    }

    private GuildSettings settings() {
        return module.settings();
    }

    private Interactions ui() {
        return core.interactions();
    }

    private String label() {
        return "/" + core.commands().settings("guild").name();
    }

    private String name(UUID uuid) {
        return core.players().byId(uuid).map(KnownPlayer::name).orElse(uuid.toString().substring(0, 8));
    }

    private static TagResolver player(String name) {
        return Placeholder.unparsed("player", name);
    }

    private static TagResolver guildName(Guild guild) {
        return TagResolver.resolver(Placeholder.unparsed("name", guild.name), Placeholder.unparsed("tag", guild.tag));
    }

    /** Member limit from the owner's permissions; the default while the owner is offline. */
    int limit(Guild guild) {
        UUID owner = guild.owner();
        Player player = owner == null ? null : Bukkit.getPlayer(owner);
        return player == null ? settings().defaultMembers()
                : core.permissions().numericLimit(player, P + "members", settings().defaultMembers());
    }

    private Guild own(Player player) throws CommandFailure {
        Guild guild = service.of(player.getUniqueId());
        if (guild == null) {
            throw new CommandFailure("guild.not-in-guild");
        }
        return guild;
    }

    private Guild named(String text) throws CommandFailure {
        Guild guild = service.byName(text);
        if (guild == null) {
            throw new CommandFailure("guild.no-such-guild", Placeholder.unparsed("name", text));
        }
        return guild;
    }

    private CommandFailure failure(GuildService.Result result, TagResolver... resolvers) {
        GuildService.Rules rules = settings().rules();
        return switch (result) {
            case ALREADY_IN_GUILD -> new CommandFailure("guild.already-in-guild");
            case TARGET_IN_GUILD -> new CommandFailure("guild.target-in-guild", resolvers);
            case NOT_IN_GUILD -> new CommandFailure("guild.not-in-guild");
            case NO_PERMISSION -> new CommandFailure("guild.no-permission");
            case FULL -> new CommandFailure("guild.full", resolvers);
            case ALREADY_INVITED -> new CommandFailure("guild.already-invited", resolvers);
            case NO_INVITE -> new CommandFailure("guild.no-invite", resolvers);
            case NOT_MEMBER -> new CommandFailure("guild.not-member", resolvers);
            case SELF -> new CommandFailure("player.self");
            case CLOSED -> new CommandFailure("guild.not-open", resolvers);
            case NAME_TAKEN -> new CommandFailure("guild.name-taken", resolvers);
            case TAG_TAKEN -> new CommandFailure("guild.tag-taken", resolvers);
            case NAME_INVALID -> new CommandFailure("guild.name-invalid", Placeholder.unparsed("min", min(rules.name().pattern())),
                    Placeholder.unparsed("max", max(rules.name().pattern())));
            case TAG_INVALID -> new CommandFailure("guild.tag-invalid", Placeholder.unparsed("min", min(rules.tag().pattern())),
                    Placeholder.unparsed("max", max(rules.tag().pattern())));
            case NO_GUILD -> new CommandFailure("guild.no-such-guild", resolvers);
            case OWNER_CANNOT_LEAVE -> new CommandFailure("guild.owner-cannot-leave");
            case RANK_TOO_HIGH -> new CommandFailure("guild.rank-too-high", resolvers);
            case ALREADY_ALLIED -> new CommandFailure("guild.already-allied", resolvers);
            case NOT_ALLIED -> new CommandFailure("guild.not-allied", resolvers);
            case ALLY_LIMIT -> new CommandFailure("guild.ally-limit", Placeholder.unparsed("limit", String.valueOf(rules.maxAllies())));
            case NOT_ENOUGH_MONEY -> new CommandFailure("guild.not-enough-money");
            case SAME_GUILD -> new CommandFailure("guild.same-guild");
            case TOO_LONG -> new CommandFailure("guild.too-long", Placeholder.unparsed("max", String.valueOf(rules.maxDescription())));
            case OK, ALLY_REQUESTED, ALLIED -> new CommandFailure("guild.not-in-guild");
        };
    }

    /** Reads the bounds back out of a {@code [...]{min,max}} pattern. */
    private static String min(String pattern) {
        return pattern.substring(pattern.lastIndexOf('{') + 1, pattern.lastIndexOf(','));
    }

    private static String max(String pattern) {
        return pattern.substring(pattern.lastIndexOf(',') + 1, pattern.lastIndexOf('}'));
    }

    void announce(Guild guild, String key, TagResolver... resolvers) {
        for (UUID member : guild.members.keySet()) {
            Player online = Bukkit.getPlayer(member);
            if (online != null) {
                core.messages().send(online, key, resolvers);
            }
        }
    }

    private Component roleName(CommandSender viewer, GuildRole role) {
        return core.messages().render(viewer, switch (role) {
            case OWNER -> "guild.role-owner";
            case OFFICER -> "guild.role-officer";
            case MEMBER -> "guild.role-member";
        });
    }

    String roleText(CommandSender viewer, GuildRole role) {
        return core.messages().plain(viewer, switch (role) {
            case OWNER -> "guild.role-owner";
            case OFFICER -> "guild.role-officer";
            case MEMBER -> "guild.role-member";
        });
    }

    // money

    private Economy economy() throws CommandFailure {
        return core.services().get(Economy.class).orElseThrow(() -> new CommandFailure("guild.economy-unavailable"));
    }

    String money(long amount) {
        return core.services().get(Economy.class).map(e -> e.defaultCurrency().format(amount)).orElse(String.valueOf(amount));
    }

    /** The founding price in minor units; 0 when free or not a valid amount. */
    private long createCost(Currency currency) {
        String raw = settings().createCost().trim();
        if (raw.isEmpty() || raw.matches("0+([.]0+)?")) {
            return 0;
        }
        return Math.max(0, currency.parse(raw));
    }

    // founding and disbanding

    /** {@code /guild create <tag> <name...>}: the tag is one word, the name may have spaces. */
    void create(CommandCall call) throws CommandFailure {
        Player player = call.player();
        call.requireSize(2);
        String tag = call.arg(0);
        String name = call.joinFrom(1);
        TagResolver names = TagResolver.resolver(Placeholder.unparsed("name", name), Placeholder.unparsed("tag", tag));
        GuildService.Result check = service.canCreate(player.getUniqueId(), name, tag);
        if (check != GuildService.Result.OK) {
            throw failure(check, names);
        }
        Economy economy = core.services().get(Economy.class).orElse(null);
        long cost = economy == null ? 0 : createCost(economy.defaultCurrency());
        if (cost == 0) {
            founded(player, name, tag, null, 0);
            return;
        }
        Currency currency = economy.defaultCurrency();
        economy.withdraw(player.getUniqueId(), currency, cost, player.getName(), "guild create").thenAccept(result -> core.sync(() -> {
            if (!result.success()) {
                core.messages().send(player, "guild.not-enough-money");
                return;
            }
            founded(player, name, tag, economy, cost);
        }));
    }

    private void founded(Player player, String name, String tag, Economy economy, long cost) {
        GuildService.Result result = service.create(player.getUniqueId(), name, tag, System.currentTimeMillis(), settings().friendlyFire());
        if (result != GuildService.Result.OK) {
            if (economy != null) {
                economy.deposit(player.getUniqueId(), economy.defaultCurrency(), cost, player.getName(), "guild create refund");
            }
            CommandFailure failure = failure(result, Placeholder.unparsed("name", name), Placeholder.unparsed("tag", tag));
            core.messages().send(player, failure.key(), failure.resolvers());
            return;
        }
        Guild guild = service.of(player.getUniqueId());
        core.audit().log(LogCategory.ADMINISTRATION, player.getName(), "founded guild", guild.name);
        if (cost > 0) {
            core.messages().send(player, "guild.created-paid", guildName(guild), Placeholder.unparsed("amount", money(cost)));
        } else {
            core.messages().send(player, "guild.created", guildName(guild));
        }
    }

    void disband(CommandCall call) throws CommandFailure {
        Guild guild;
        if (call.size() > 0) {
            call.require(P + "admin.disband");
            guild = named(call.joinFrom(0));
        } else {
            Player player = call.player();
            guild = own(player);
            if (guild.role(player.getUniqueId()) != GuildRole.OWNER) {
                throw new CommandFailure("guild.no-permission");
            }
        }
        if (guild.bank > 0 && core.services().get(Economy.class).isEmpty()) {
            throw new CommandFailure("guild.economy-unavailable");
        }
        if (!ui().confirmed(call, M, "guild.confirm-disband", guildName(guild))) {
            return;
        }
        disband(call.sender(), guild);
    }

    private void disband(CommandSender sender, Guild guild) {
        long bank = guild.bank;
        UUID owner = guild.owner();
        List<UUID> members = service.disband(guild.id);
        if (members == null) {
            core.messages().send(sender, "guild.no-such-guild", guildName(guild));
            return;
        }
        if (bank > 0 && owner != null) {
            core.services().get(Economy.class).ifPresent(economy ->
                    economy.deposit(owner, economy.defaultCurrency(), bank, sender.getName(), "guild disbanded: " + guild.name));
        }
        for (UUID member : members) {
            Player online = Bukkit.getPlayer(member);
            if (online != null) {
                core.messages().send(online, "guild.disbanded", guildName(guild));
                if (bank > 0 && owner != null) {
                    core.messages().send(online, "guild.bank-paid-out", Placeholder.unparsed("amount", money(bank)), player(name(owner)));
                }
            }
        }
        if (!(sender instanceof Player p && members.contains(p.getUniqueId()))) {
            core.messages().send(sender, "guild.disbanded", guildName(guild));
        }
        core.audit().log(LogCategory.ADMINISTRATION, sender.getName(), "disbanded guild", guild.name);
    }

    // members

    void invite(CommandCall call) throws CommandFailure {
        Player player = call.player();
        Player target = call.online(0);
        Guild guild = own(player);
        long now = System.currentTimeMillis();
        GuildService.Result result = service.invite(player.getUniqueId(), target.getUniqueId(), now,
                now + settings().inviteExpiry().toMillis(), limit(guild));
        if (result != GuildService.Result.OK) {
            throw failure(result, player(target.getName()), Placeholder.unparsed("limit", String.valueOf(limit(guild))));
        }
        call.reply("guild.invite-sent", player(target.getName()));
        core.messages().send(target, "guild.invite-received", player(player.getName()), guildName(guild));
        UUID targetId = target.getUniqueId();
        int id = guild.id;
        ui().sendRow(target, M,
                Button.run(ButtonRole.POSITIVE, "interactive.button.accept", "guild", "accept", guild.tag)
                        .group(ButtonGroup.REQUESTS).hover("guild.hover-accept")
                        .guard(p -> stillInvited(targetId, id)).once(),
                Button.run(ButtonRole.NEGATIVE, "interactive.button.deny", "guild", "deny", guild.tag)
                        .group(ButtonGroup.REQUESTS).hover("guild.hover-deny")
                        .guard(p -> stillInvited(targetId, id)).once());
    }

    private boolean stillInvited(UUID target, int guild) {
        Guild found = service.byId(guild);
        return found != null && service.findInvite(target, found, System.currentTimeMillis()) != null;
    }

    void accept(CommandCall call) throws CommandFailure {
        Player player = call.player();
        long now = System.currentTimeMillis();
        Guild from = call.size() > 0 ? named(call.joinFrom(0)) : null;
        GuildService.Invite invite = service.findInvite(player.getUniqueId(), from, now);
        if (invite == null) {
            throw from == null ? new CommandFailure("guild.no-invites") : new CommandFailure("guild.no-invite", guildName(from));
        }
        Guild guild = service.byId(invite.guild());
        GuildService.Result result = service.accept(player.getUniqueId(), invite, now, limit(guild));
        if (result != GuildService.Result.OK) {
            throw failure(result, guildName(guild), Placeholder.unparsed("limit", String.valueOf(limit(guild))));
        }
        joined(player, guild);
    }

    private void joined(Player player, Guild guild) {
        for (UUID member : guild.members.keySet()) {
            Player online = Bukkit.getPlayer(member);
            if (online != null && !online.equals(player)) {
                core.messages().send(online, "guild.joined", player(player.getName()));
            }
        }
        core.messages().send(player, "guild.you-joined", guildName(guild));
    }

    void deny(CommandCall call) throws CommandFailure {
        Player player = call.player();
        Guild from = call.size() > 0 ? named(call.joinFrom(0)) : null;
        GuildService.Invite invite = service.findInvite(player.getUniqueId(), from, System.currentTimeMillis());
        if (invite == null || !service.deny(player.getUniqueId(), invite)) {
            throw from == null ? new CommandFailure("guild.no-invites") : new CommandFailure("guild.no-invite", guildName(from));
        }
        Guild guild = service.byId(invite.guild());
        if (guild != null) {
            call.reply("guild.denied", guildName(guild));
        }
        Player inviter = Bukkit.getPlayer(invite.inviter());
        if (inviter != null) {
            core.messages().send(inviter, "guild.invite-declined", player(player.getName()));
        }
    }

    void join(CommandCall call) throws CommandFailure {
        Player player = call.player();
        call.requireSize(1);
        Guild guild = named(call.joinFrom(0));
        GuildService.Result result = service.join(player.getUniqueId(), guild, System.currentTimeMillis(), limit(guild));
        if (result != GuildService.Result.OK) {
            throw failure(result, guildName(guild), Placeholder.unparsed("limit", String.valueOf(limit(guild))));
        }
        joined(player, guild);
    }

    void leave(CommandCall call) throws CommandFailure {
        Player player = call.player();
        Guild guild = own(player);
        if (guild.role(player.getUniqueId()) == GuildRole.OWNER && guild.size() > 1) {
            throw new CommandFailure("guild.owner-cannot-leave");
        }
        if (guild.role(player.getUniqueId()) == GuildRole.OWNER) {
            // alone in the guild: leaving disbands it, and the bank goes back to the owner
            if (guild.bank > 0 && core.services().get(Economy.class).isEmpty()) {
                throw new CommandFailure("guild.economy-unavailable");
            }
            if (!ui().confirmed(call, M, "guild.confirm-disband", guildName(guild))) {
                return;
            }
            disband(player, guild);
            return;
        }
        leave(player);
    }

    private void leave(Player player) {
        GuildService.Leave leave = service.leave(player.getUniqueId());
        if (leave == null) {
            core.messages().send(player, "guild.not-in-guild");
            return;
        }
        core.messages().send(player, "guild.you-left", guildName(leave.guild()));
        announce(leave.guild(), "guild.left", player(player.getName()));
    }

    void kick(CommandCall call) throws CommandFailure {
        Player player = call.player();
        Guild guild = own(player);
        KnownPlayer target = call.known(0);
        if (!guild.members.containsKey(target.uuid())) {
            throw new CommandFailure("guild.not-member", player(target.name()));
        }
        if (!service.can(player.getUniqueId(), GuildAction.KICK)) {
            throw new CommandFailure("guild.no-permission");
        }
        if (!ui().confirmed(call, M, "guild.confirm-kick", player(target.name()))) {
            return;
        }
        kick(player, target.uuid());
    }

    private void kick(Player actor, UUID target) {
        Guild guild = service.of(actor.getUniqueId());
        GuildService.Result result = service.kick(actor.getUniqueId(), target);
        if (result != GuildService.Result.OK) {
            CommandFailure failure = failure(result, player(name(target)));
            core.messages().send(actor, failure.key(), failure.resolvers());
            return;
        }
        announce(guild, "guild.kicked", player(name(target)));
        Player online = Bukkit.getPlayer(target);
        if (online != null) {
            core.messages().send(online, "guild.you-kicked", guildName(guild));
        }
    }

    void promote(CommandCall call) throws CommandFailure {
        rank(call.player(), call.known(0).uuid(), true);
    }

    void demote(CommandCall call) throws CommandFailure {
        rank(call.player(), call.known(0).uuid(), false);
    }

    private void rank(Player actor, UUID target, boolean up) throws CommandFailure {
        Guild guild = own(actor);
        GuildService.Result result = up ? service.promote(actor.getUniqueId(), target) : service.demote(actor.getUniqueId(), target);
        if (result != GuildService.Result.OK) {
            throw failure(result, player(name(target)));
        }
        GuildRole role = guild.role(target);
        for (UUID member : guild.members.keySet()) {
            Player online = Bukkit.getPlayer(member);
            if (online != null) {
                core.messages().send(online, "guild.rank-changed", player(name(target)), Placeholder.component("role", roleName(online, role)));
            }
        }
    }

    void transfer(CommandCall call) throws CommandFailure {
        Player player = call.player();
        Guild guild = own(player);
        KnownPlayer target = call.known(0);
        if (guild.role(player.getUniqueId()) != GuildRole.OWNER) {
            throw new CommandFailure("guild.no-permission");
        }
        if (!guild.members.containsKey(target.uuid())) {
            throw new CommandFailure("guild.not-member", player(target.name()));
        }
        if (!ui().confirmed(call, M, "guild.confirm-transfer", player(target.name()))) {
            return;
        }
        transfer(player, target.uuid());
    }

    private void transfer(Player owner, UUID target) {
        Guild guild = service.of(owner.getUniqueId());
        GuildService.Result result = service.transfer(owner.getUniqueId(), target);
        if (result != GuildService.Result.OK) {
            CommandFailure failure = failure(result, player(name(target)));
            core.messages().send(owner, failure.key(), failure.resolvers());
            return;
        }
        announce(guild, "guild.new-owner", player(name(target)));
    }

    // settings of a guild

    void open(CommandCall call) throws CommandFailure {
        Player player = call.player();
        Guild guild = own(player);
        GuildService.Result result = service.toggleOpen(player.getUniqueId());
        if (result != GuildService.Result.OK) {
            throw failure(result);
        }
        announce(guild, guild.open ? "guild.open-on" : "guild.open-off");
    }

    void friendlyFire(CommandCall call) throws CommandFailure {
        Player player = call.player();
        Guild guild = own(player);
        GuildService.Result result = service.toggleFriendlyFire(player.getUniqueId());
        if (result != GuildService.Result.OK) {
            throw failure(result);
        }
        announce(guild, guild.friendlyFire ? "guild.friendly-fire-on" : "guild.friendly-fire-off");
    }

    void rename(CommandCall call) throws CommandFailure {
        Player player = call.player();
        call.requireSize(1);
        String name = call.joinFrom(0);
        Guild guild = own(player);
        GuildService.Result result = service.rename(player.getUniqueId(), name);
        if (result != GuildService.Result.OK) {
            throw failure(result, Placeholder.unparsed("name", name), Placeholder.unparsed("tag", guild.tag));
        }
        announce(guild, "guild.renamed", guildName(guild));
    }

    void retag(CommandCall call) throws CommandFailure {
        Player player = call.player();
        call.requireSize(1);
        Guild guild = own(player);
        GuildService.Result result = service.retag(player.getUniqueId(), call.arg(0));
        if (result != GuildService.Result.OK) {
            throw failure(result, Placeholder.unparsed("name", guild.name), Placeholder.unparsed("tag", call.arg(0)));
        }
        announce(guild, "guild.retagged", guildName(guild));
    }

    void describe(CommandCall call) throws CommandFailure {
        Player player = call.player();
        Guild guild = own(player);
        GuildService.Result result = service.describe(player.getUniqueId(), call.size() == 0 ? "" : call.joinFrom(0));
        if (result != GuildService.Result.OK) {
            throw failure(result);
        }
        announce(guild, "guild.described");
    }

    // home

    void setHome(CommandCall call) throws CommandFailure {
        Player player = call.player();
        own(player);
        Location l = player.getLocation();
        GuildService.Result result = service.setHome(player.getUniqueId(),
                new Guild.Home(l.getWorld().getName(), l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch()));
        if (result != GuildService.Result.OK) {
            throw failure(result);
        }
        call.reply("guild.home-set");
    }

    void home(CommandCall call) throws CommandFailure {
        Player player = call.player();
        Guild guild = own(player);
        Guild.Home home = guild.home;
        if (home == null) {
            throw new CommandFailure("guild.no-home");
        }
        World world = Bukkit.getWorld(home.world());
        if (world == null) {
            throw new CommandFailure("guild.home-world-missing");
        }
        Teleports teleports = core.services().get(Teleports.class).orElseThrow(() -> new CommandFailure("guild.teleport-unavailable"));
        teleports.teleport(player, new Location(world, home.x(), home.y(), home.z(), home.yaw(), home.pitch()), "guild");
    }

    // bank

    void bank(CommandCall call) throws CommandFailure {
        Guild guild = own(call.player());
        economy();
        call.reply("guild.bank", Placeholder.unparsed("balance", money(guild.bank)));
    }

    void deposit(CommandCall call) throws CommandFailure {
        Player player = call.player();
        call.requireSize(1);
        Guild guild = own(player);
        Economy economy = economy();
        Currency currency = economy.defaultCurrency();
        long amount = currency.parse(call.arg(0));
        if (amount <= 0) {
            throw new CommandFailure("guild.invalid-amount", Placeholder.unparsed("amount", call.arg(0)));
        }
        int id = guild.id;
        economy.withdraw(player.getUniqueId(), currency, amount, player.getName(), "guild deposit: " + guild.name)
                .thenAccept(result -> core.sync(() -> {
                    if (!result.success()) {
                        core.messages().send(player, "guild.not-enough-money");
                        return;
                    }
                    if (service.deposit(id, amount) != GuildService.Result.OK) {
                        // the guild was disbanded meanwhile, or the bank is full: give the money back
                        economy.deposit(player.getUniqueId(), currency, amount, player.getName(), "guild deposit refund");
                        core.messages().send(player, "guild.not-in-guild");
                        return;
                    }
                    core.messages().send(player, "guild.deposited", Placeholder.unparsed("amount", currency.format(amount)),
                            Placeholder.unparsed("balance", currency.format(guild.bank)));
                }));
    }

    void withdraw(CommandCall call) throws CommandFailure {
        Player player = call.player();
        call.requireSize(1);
        Guild guild = own(player);
        Economy economy = economy();
        Currency currency = economy.defaultCurrency();
        long amount = currency.parse(call.arg(0));
        if (amount <= 0) {
            throw new CommandFailure("guild.invalid-amount", Placeholder.unparsed("amount", call.arg(0)));
        }
        GuildService.Result result = service.withdraw(player.getUniqueId(), amount);
        if (result == GuildService.Result.NOT_ENOUGH_MONEY) {
            throw new CommandFailure("guild.bank-too-low", Placeholder.unparsed("balance", currency.format(guild.bank)));
        }
        if (result != GuildService.Result.OK) {
            throw failure(result);
        }
        int id = guild.id;
        economy.deposit(player.getUniqueId(), currency, amount, player.getName(), "guild withdraw: " + guild.name)
                .thenAccept(paid -> core.sync(() -> {
                    if (!paid.success()) {
                        service.deposit(id, amount);
                        core.messages().send(player, "guild.withdraw-failed");
                        return;
                    }
                    core.messages().send(player, "guild.withdrew", Placeholder.unparsed("amount", currency.format(amount)),
                            Placeholder.unparsed("balance", currency.format(guild.bank)));
                }));
    }

    // alliances

    void ally(CommandCall call) throws CommandFailure {
        Player player = call.player();
        call.requireSize(1);
        Guild guild = own(player);
        Guild other = named(call.joinFrom(0));
        long now = System.currentTimeMillis();
        GuildService.Result result = service.ally(player.getUniqueId(), other, now, now + settings().inviteExpiry().toMillis());
        switch (result) {
            case ALLY_REQUESTED -> {
                call.reply("guild.ally-requested", guildName(other));
                for (UUID member : other.members.keySet()) {
                    Player online = Bukkit.getPlayer(member);
                    if (online != null && service.can(member, GuildAction.ALLY)) {
                        core.messages().send(online, "guild.ally-request-received", guildName(guild),
                                Placeholder.unparsed("command", label() + " ally " + guild.tag));
                    }
                }
            }
            case ALLIED -> {
                announce(guild, "guild.allied", guildName(other));
                announce(other, "guild.allied", guildName(guild));
            }
            default -> throw failure(result, guildName(other));
        }
    }

    void unally(CommandCall call) throws CommandFailure {
        Player player = call.player();
        call.requireSize(1);
        Guild guild = own(player);
        Guild other = named(call.joinFrom(0));
        GuildService.Result result = service.unally(player.getUniqueId(), other);
        if (result != GuildService.Result.OK) {
            throw failure(result, guildName(other));
        }
        announce(guild, "guild.ally-ended", guildName(other));
        announce(other, "guild.ally-ended", guildName(guild));
    }

    // chat

    void chat(CommandCall call) throws CommandFailure {
        Player player = call.player();
        call.requireSize(1);
        Guild guild = own(player);
        Component message = Component.text(call.joinFrom(0));
        List<Player> receivers = online(guild, player);
        if (receivers.isEmpty()) {
            throw new CommandFailure("guild.nobody-online");
        }
        receivers.add(player);
        for (Player receiver : receivers) {
            core.messages().send(receiver, "guild.chat", Placeholder.unparsed("tag", guild.tag), player(player.getName()),
                    Placeholder.component("message", message));
        }
    }

    void allyChat(CommandCall call) throws CommandFailure {
        Player player = call.player();
        call.requireSize(1);
        Guild guild = own(player);
        Component message = Component.text(call.joinFrom(0));
        List<Player> receivers = online(guild, player);
        int allies = 0;
        for (int id : guild.allies) {
            Guild ally = service.byId(id);
            if (ally != null) {
                List<Player> members = online(ally, player);
                allies += members.size();
                receivers.addAll(members);
            }
        }
        if (allies == 0) {
            throw new CommandFailure("guild.no-allies-online");
        }
        receivers.add(player);
        for (Player receiver : receivers) {
            core.messages().send(receiver, "guild.ally-chat", Placeholder.unparsed("tag", guild.tag), player(player.getName()),
                    Placeholder.component("message", message));
        }
    }

    private static List<Player> online(Guild guild, Player except) {
        List<Player> list = new ArrayList<>();
        for (UUID member : guild.members.keySet()) {
            Player online = Bukkit.getPlayer(member);
            if (online != null && !online.equals(except) && except.canSee(online)) {
                list.add(online);
            }
        }
        return list;
    }

    // information

    void info(CommandCall call) throws CommandFailure {
        Guild guild = call.size() > 0 ? named(call.joinFrom(0)) : own(call.player());
        CommandSender viewer = call.sender();
        List<Component> names = new ArrayList<>();
        int online = 0;
        for (Guild.Member member : guild.ordered()) {
            Player player = Bukkit.getPlayer(member.uuid());
            boolean visible = player != null && (!(viewer instanceof Player v) || v.canSee(player));
            online += visible ? 1 : 0;
            names.add(core.messages().render(viewer, visible ? "guild.member-online" : "guild.member-offline", player(name(member.uuid()))));
        }
        List<Component> allies = new ArrayList<>();
        for (int id : guild.allies) {
            Guild ally = service.byId(id);
            if (ally != null) {
                allies.add(Component.text(ally.name + " [" + ally.tag + "]"));
            }
        }
        Component none = core.messages().render(viewer, "guild.none-word");
        core.messages().send(viewer, "guild.info-header", guildName(guild));
        if (!guild.description.isEmpty()) {
            core.messages().send(viewer, "guild.info-description", Placeholder.unparsed("description", guild.description));
        }
        UUID owner = guild.owner();
        core.messages().send(viewer, "guild.info-owner", Placeholder.unparsed("owner", owner == null ? "-" : name(owner)));
        int limit = limit(guild);
        core.messages().send(viewer, "guild.info-members", Placeholder.unparsed("size", String.valueOf(guild.size())),
                Placeholder.unparsed("limit", limit == Integer.MAX_VALUE ? "∞" : String.valueOf(limit)),
                Placeholder.unparsed("online", String.valueOf(online)),
                Placeholder.component("members", Component.join(JoinConfiguration.commas(true), names)));
        if (core.services().get(Economy.class).isPresent()) {
            core.messages().send(viewer, "guild.info-bank", Placeholder.unparsed("balance", money(guild.bank)));
        }
        core.messages().send(viewer, "guild.info-allies",
                Placeholder.component("allies", allies.isEmpty() ? none : Component.join(JoinConfiguration.commas(true), allies)));
        core.messages().send(viewer, "guild.info-settings",
                Placeholder.component("open", core.messages().render(viewer, guild.open ? "guild.word-on" : "guild.word-off")),
                Placeholder.component("friendly_fire", core.messages().render(viewer, guild.friendlyFire ? "guild.word-on" : "guild.word-off")),
                Placeholder.unparsed("date", Times.date(guild.created)));
    }

    void list(CommandCall call) throws CommandFailure {
        boolean byBank = call.size() > 0 && call.arg(0).equalsIgnoreCase("bank");
        int pageArg = call.size() > 0 && !call.arg(0).equalsIgnoreCase("bank") && !call.arg(0).equalsIgnoreCase("members") ? 0 : 1;
        List<Guild> ranking = service.ranking(byBank);
        if (ranking.isEmpty()) {
            throw new CommandFailure("guild.list-empty");
        }
        int pages = Math.max(1, (ranking.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        int page = call.size() > pageArg ? call.integer(pageArg, 1, pages) : 1;
        CommandSender viewer = call.sender();
        core.messages().send(viewer, byBank ? "guild.list-header-bank" : "guild.list-header-members",
                Placeholder.unparsed("page", String.valueOf(page)), Placeholder.unparsed("pages", String.valueOf(pages)));
        for (int i = (page - 1) * PAGE_SIZE; i < Math.min(ranking.size(), page * PAGE_SIZE); i++) {
            Guild guild = ranking.get(i);
            Component value = byBank ? Component.text(money(guild.bank))
                    : core.messages().render(viewer, "guild.value-members", Placeholder.unparsed("size", String.valueOf(guild.size())));
            core.messages().send(viewer, "guild.list-line", Placeholder.unparsed("rank", String.valueOf(i + 1)), guildName(guild),
                    Placeholder.component("value", value));
        }
    }

    // join and quit

    void joinedServer(Player player) {
        Guild guild = service.of(player.getUniqueId());
        if (guild == null || !settings().joinNotices()) {
            return;
        }
        for (Player other : online(guild, player)) {
            if (other.canSee(player)) {
                core.messages().send(other, "guild.member-joined-server", player(player.getName()));
            }
        }
    }

    void leftServer(Player player) {
        Guild guild = service.of(player.getUniqueId());
        if (guild == null || !settings().joinNotices()) {
            return;
        }
        for (Player other : online(guild, player)) {
            core.messages().send(other, "guild.member-left-server", player(player.getName()));
        }
    }

    // menu

    void openMenu(Player viewer, int page) {
        Guild guild = service.of(viewer.getUniqueId());
        if (guild == null) {
            core.messages().send(viewer, "guild.no-guild-hint", Placeholder.unparsed("command", label() + " create"));
            return;
        }
        new PagedMenu<>(core.messages(), "guild.menu-title", guild.ordered(), 6, (v, member) -> {
            Player online = Bukkit.getPlayer(member.uuid());
            boolean visible = online != null && v.canSee(online);
            Component status = core.messages().render(v, visible ? "guild.state-online" : "guild.state-offline");
            return new PagedMenu.Entry(Heads.of(member.uuid(), name(member.uuid()),
                    core.messages().render(v, "guild.item", player(name(member.uuid()))),
                    core.messages().lines(v, "guild.item-lore", Placeholder.component("role", roleName(v, member.role())),
                            Placeholder.component("status", status), Placeholder.unparsed("since", Times.date(member.joined())))),
                    (clicker, click) -> {
                        clicker.closeInventory();
                        openOptions(clicker, member.uuid());
                    });
        }).open(viewer, page);
    }

    private void openOptions(Player player, UUID member) {
        Guild guild = service.of(player.getUniqueId());
        if (guild == null || !guild.members.containsKey(member)) {
            return;
        }
        String memberName = name(member);
        List<ActionButton> buttons = new ArrayList<>();
        if (member.equals(player.getUniqueId())) {
            if (guild.role(member) != GuildRole.OWNER) {
                buttons.add(core.dialogs().button(player, core.messages().render(player, "guild.option-leave"), Component.empty(),
                        p -> core.dialogs().confirm(p, core.messages().render(p, "guild.option-leave"), List.of(), this::leave)));
            }
        } else {
            GuildRole own = guild.role(player.getUniqueId());
            GuildRole theirs = guild.role(member);
            if (service.can(player.getUniqueId(), GuildAction.PROMOTE) && own.above(theirs)) {
                buttons.add(action(player, "guild.option-promote", p -> rank(p, member, true)));
                buttons.add(action(player, "guild.option-demote", p -> rank(p, member, false)));
            }
            if (service.can(player.getUniqueId(), GuildAction.KICK) && own.above(theirs)) {
                buttons.add(core.dialogs().button(player, core.messages().render(player, "guild.option-kick"), Component.empty(),
                        p -> core.dialogs().confirm(p, core.messages().render(p, "guild.option-kick"),
                                List.of(core.messages().render(p, "guild.confirm-kick", player(memberName))), q -> kick(q, member))));
            }
            if (own == GuildRole.OWNER) {
                buttons.add(core.dialogs().button(player, core.messages().render(player, "guild.option-transfer"), Component.empty(),
                        p -> core.dialogs().confirm(p, core.messages().render(p, "guild.option-transfer"),
                                List.of(core.messages().render(p, "guild.confirm-transfer", player(memberName))), q -> transfer(q, member))));
            }
        }
        if (!buttons.isEmpty()) {
            core.dialogs().showMenu(player, core.messages().render(player, "guild.item", player(memberName)), List.of(), buttons, 1);
        }
    }

    private interface Action {
        void run(Player player) throws CommandFailure;
    }

    private ActionButton action(Player player, String labelKey, Action action) {
        return core.dialogs().button(player, core.messages().render(player, labelKey), Component.empty(), p -> {
            try {
                action.run(p);
            } catch (CommandFailure failure) {
                core.messages().send(p, failure.key(), failure.resolvers());
            }
        });
    }
}
