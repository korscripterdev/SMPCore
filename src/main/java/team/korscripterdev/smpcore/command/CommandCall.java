package team.korscripterdev.smpcore.command;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import team.korscripterdev.smpcore.localization.Messages;
import team.korscripterdev.smpcore.permission.PermissionService;
import team.korscripterdev.smpcore.player.KnownPlayer;
import team.korscripterdev.smpcore.player.PlayerLookup;

import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One invocation of a command: sender, label, arguments and the helpers handlers use to parse them.
 */
public final class CommandCall {

    private static final Pattern ARG = Pattern.compile("\\{([a-z0-9-]+)}");

    private final CommandSender sender;
    private final String label;
    private final String[] args;
    private final String usage;
    private final Messages messages;
    private final PermissionService permissions;
    private final PlayerLookup players;
    private final Origin origin;

    /** The command as the sender typed it, before subcommands were split off, so it can be run again. */
    public record Origin(CommandSpec spec, String label, String[] args) {
        public Origin {
            args = args.clone();
        }

        @Override
        public String[] args() {
            return args.clone();
        }
    }

    public CommandCall(CommandSender sender, String label, String[] args, String usage,
                       Messages messages, PermissionService permissions, PlayerLookup players) {
        this(sender, label, args, usage, messages, permissions, players, null);
    }

    public CommandCall(CommandSender sender, String label, String[] args, String usage,
                       Messages messages, PermissionService permissions, PlayerLookup players, Origin origin) {
        this.origin = origin;
        this.sender = sender;
        this.label = label;
        this.args = args;
        this.usage = usage;
        this.messages = messages;
        this.permissions = permissions;
        this.players = players;
    }

    /** A call for a subcommand: the first argument becomes part of the label. */
    public CommandCall shift(String subUsage) {
        return new CommandCall(sender, label + " " + args[0], Arrays.copyOfRange(args, 1, args.length),
                subUsage, messages, permissions, players, origin);
    }

    /** The full command this call belongs to, or null for calls not made through the registry. */
    public Origin origin() {
        return origin;
    }

    public CommandSender sender() {
        return sender;
    }

    public String label() {
        return label;
    }

    public String[] args() {
        return args.clone();
    }

    public int size() {
        return args.length;
    }

    public String arg(int index) {
        return args[index];
    }

    public String argOr(int index, String fallback) {
        return index < args.length ? args[index] : fallback;
    }

    /** The argument being typed while suggestions are requested. */
    public String last() {
        return args.length == 0 ? "" : args[args.length - 1];
    }

    public String joinFrom(int index) {
        if (index >= args.length) {
            return "";
        }
        return String.join(" ", Arrays.copyOfRange(args, index, args.length));
    }

    public Messages messages() {
        return messages;
    }

    public PermissionService permissions() {
        return permissions;
    }

    public PlayerLookup players() {
        return players;
    }

    public boolean has(String permission) {
        return permissions.has(sender, permission);
    }

    public void require(String permission) throws CommandFailure {
        if (!has(permission)) {
            throw new CommandFailure("command.no-permission");
        }
    }

    public Player player() throws CommandFailure {
        if (sender instanceof Player player) {
            return player;
        }
        throw new CommandFailure("command.player-only");
    }

    public void requireSize(int count) throws CommandFailure {
        if (args.length < count) {
            throw usage();
        }
    }

    public CommandFailure usage() {
        return new CommandFailure("command.usage", Placeholder.unparsed("usage", "/" + label + (usage.isEmpty() ? "" : " " + localizedUsage())));
    }

    public String localizedUsage() {
        String locale = messages.localeOf(sender);
        Matcher matcher = ARG.matcher(usage);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String word = messages.raw(locale, "arg." + matcher.group(1));
            matcher.appendReplacement(out, Matcher.quoteReplacement("<" + (word == null ? matcher.group(1) : word) + ">"));
        }
        matcher.appendTail(out);
        return out.toString().replace("[<", "[").replace(">]", "]");
    }

    public Player online(int index) throws CommandFailure {
        requireSize(index + 1);
        Player target = Bukkit.getPlayerExact(args[index]);
        if (target == null) {
            target = Bukkit.getPlayer(args[index]);
        }
        if (target == null || (sender instanceof Player viewer && !viewer.canSee(target) && !has("smpcore.admin.see-hidden"))) {
            throw new CommandFailure("player.not-online", Placeholder.unparsed("player", args[index]));
        }
        return target;
    }

    public KnownPlayer known(int index) throws CommandFailure {
        requireSize(index + 1);
        return players.byName(args[index])
                .orElseThrow(() -> new CommandFailure("player.unknown", Placeholder.unparsed("player", args[index])));
    }

    public int integer(int index, int min, int max) throws CommandFailure {
        requireSize(index + 1);
        try {
            int value = Integer.parseInt(args[index]);
            if (value < min || value > max) {
                throw new NumberFormatException();
            }
            return value;
        } catch (NumberFormatException e) {
            throw new CommandFailure("command.invalid-number", Placeholder.unparsed("value", args[index]),
                    Placeholder.unparsed("min", String.valueOf(min)), Placeholder.unparsed("max", String.valueOf(max)));
        }
    }

    public void reply(String key, TagResolver... resolvers) {
        messages.send(sender, key, resolvers);
    }
}
