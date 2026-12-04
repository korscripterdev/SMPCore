package team.korscripterdev.smpcore.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import team.korscripterdev.smpcore.audit.AuditLog;
import team.korscripterdev.smpcore.audit.LogCategory;
import team.korscripterdev.smpcore.configuration.Durations;
import team.korscripterdev.smpcore.configuration.SettingsReader;
import team.korscripterdev.smpcore.configuration.YamlFile;
import team.korscripterdev.smpcore.interactive.Button;
import team.korscripterdev.smpcore.localization.Messages;
import team.korscripterdev.smpcore.permission.PermissionService;
import team.korscripterdev.smpcore.player.PlayerLookup;
import team.korscripterdev.smpcore.registry.FeatureRegistry;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Owns every SMPCore command. Labels are registered once at startup through Brigadier; everything else
 * (enabled state, permission, cooldown, worlds) is read on each call so it can change on reload.
 */
public final class CommandRegistry {

    public static final String COOLDOWN_BYPASS = "smpcore.bypass.cooldown";

    private final Logger logger;
    private final Messages messages;
    private final PermissionService permissions;
    private final PlayerLookup players;
    private final FeatureRegistry features;
    private final AuditLog audit;
    private final Map<String, CommandSpec> specs = new LinkedHashMap<>();
    private volatile Map<String, CommandSettings> settings = Map.of();
    private final Map<String, List<String>> registeredLabels = new ConcurrentHashMap<>();
    private final Map<String, Map<UUID, Long>> cooldowns = new ConcurrentHashMap<>();
    private final List<CommandGuard> guards = new CopyOnWriteArrayList<>();
    private volatile BiConsumer<CommandSender, List<Button>> followUps = (sender, buttons) -> { };
    private volatile Predicate<String> moduleEnabled = module -> true;

    public CommandRegistry(Logger logger, Messages messages, PermissionService permissions, PlayerLookup players,
                           FeatureRegistry features, AuditLog audit) {
        this.logger = logger;
        this.messages = messages;
        this.permissions = permissions;
        this.players = players;
        this.features = features;
        this.audit = audit;
    }

    public void bindModuleState(Predicate<String> moduleEnabled) {
        this.moduleEnabled = moduleEnabled;
    }

    public synchronized void declare(CommandSpec spec) {
        if (specs.putIfAbsent(spec.id(), spec) != null) {
            throw new IllegalStateException("Command id " + spec.id() + " is declared twice");
        }
    }

    public synchronized Collection<CommandSpec> specs() {
        return List.copyOf(specs.values());
    }

    public CommandSpec spec(String id) {
        return specs.get(id);
    }

    public CommandSettings settings(String id) {
        CommandSettings value = settings.get(id);
        if (value == null) {
            CommandSpec spec = specs.get(id);
            return spec == null ? null : CommandSettings.defaults(spec);
        }
        return value;
    }

    public void addGuard(CommandGuard guard) {
        guards.add(guard);
    }

    public void removeGuard(CommandGuard guard) {
        guards.remove(guard);
    }

    /**
     * Reads commands/<module>.yml for every module, writing defaults for commands that are not listed yet.
     * Nothing is applied when {@code apply} is false; problems are returned either way.
     */
    public synchronized List<String> loadSettings(Path directory, boolean apply) {
        List<String> problems = new ArrayList<>();
        Map<String, CommandSettings> loaded = new HashMap<>();
        Map<String, List<CommandSpec>> byModule = new TreeMap<>();
        for (CommandSpec spec : specs.values()) {
            byModule.computeIfAbsent(spec.module(), k -> new ArrayList<>()).add(spec);
        }
        for (Map.Entry<String, List<CommandSpec>> entry : byModule.entrySet()) {
            YamlFile file = new YamlFile(directory.resolve(entry.getKey() + ".yml"));
            try {
                file.load();
                boolean changed = false;
                for (CommandSpec spec : entry.getValue()) {
                    ConfigurationSection section = file.yaml().getConfigurationSection(spec.id());
                    if (section == null) {
                        section = file.yaml().createSection(spec.id());
                        CommandSettings.defaults(spec).writeTo(section);
                        changed = true;
                    }
                    SettingsReader reader = new SettingsReader(section, "commands/" + entry.getKey() + ".yml:" + spec.id());
                    loaded.put(spec.id(), CommandSettings.read(reader, spec));
                    problems.addAll(reader.problems());
                }
                if (changed && apply) {
                    file.save();
                }
            } catch (Exception e) {
                problems.add("commands/" + entry.getKey() + ".yml: " + e.getMessage());
            }
        }
        problems.addAll(conflicts(loaded));
        if (apply) {
            this.settings = Map.copyOf(loaded);
        }
        return problems;
    }

    /** Lists labels claimed by more than one enabled SMPCore command. */
    static List<String> conflicts(Map<String, CommandSettings> settings) {
        Map<String, String> owners = new HashMap<>();
        List<String> problems = new ArrayList<>();
        settings.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            if (!entry.getValue().enabled()) {
                return;
            }
            for (String label : entry.getValue().labels()) {
                String owner = owners.putIfAbsent(label, entry.getKey());
                if (owner != null && !owner.equals(entry.getKey())) {
                    problems.add("Command label /" + label + " is used by both " + owner + " and " + entry.getKey());
                }
            }
        });
        return problems;
    }

    /** Labels that need a restart because they differ from what was registered at startup. */
    public List<String> pendingLabelChanges() {
        List<String> pending = new ArrayList<>();
        for (Map.Entry<String, List<String>> entry : registeredLabels.entrySet()) {
            CommandSettings current = settings(entry.getKey());
            if (current != null && !Set.copyOf(current.labels()).equals(Set.copyOf(entry.getValue()))) {
                pending.add(entry.getKey());
            }
        }
        return pending;
    }

    public void registerAll(Commands commands) {
        Set<String> claimed = new java.util.HashSet<>();
        for (CommandSpec spec : specs()) {
            CommandSettings config = settings(spec.id());
            List<String> labels = new ArrayList<>();
            for (String label : config.labels()) {
                if (claimed.add(label)) {
                    labels.add(label);
                }
            }
            if (labels.isEmpty()) {
                logger.warning("Command " + spec.id() + " has no free label and was not registered");
                continue;
            }
            String root = labels.getFirst();
            LiteralCommandNode<CommandSourceStack> node = Commands.literal(root)
                    .requires(source -> canSee(source.getSender(), spec))
                    .executes(ctx -> dispatch(spec, ctx, ""))
                    .then(Commands.argument("arguments", StringArgumentType.greedyString())
                            .suggests((ctx, builder) -> suggest(spec, ctx, builder))
                            .executes(ctx -> dispatch(spec, ctx, StringArgumentType.getString(ctx, "arguments"))))
                    .build();
            Set<String> registered = commands.register(node, plainDescription(spec), labels.subList(1, labels.size()));
            registeredLabels.put(spec.id(), List.copyOf(config.labels()));
            for (String label : labels) {
                if (!registered.contains(label)) {
                    logger.warning("/" + label + " (" + spec.id() + ") is already taken by another plugin; use /smpcore:" + label);
                }
            }
        }
    }

    private String plainDescription(CommandSpec spec) {
        if (spec.feature().isEmpty()) {
            return "";
        }
        String text = messages.raw(messages.serverLocale(), "feature." + spec.feature());
        return text == null ? "" : net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                .serialize(messages.deserialize(text));
    }

    /** Whether the command shows up for this sender (tab completion, help, client command tree). */
    public boolean canSee(CommandSender sender, CommandSpec spec) {
        CommandSettings config = settings(spec.id());
        if (config == null || !config.enabled() || !moduleEnabled.test(spec.module()) || !features.isActive(spec.feature())) {
            return false;
        }
        if (!(sender instanceof Player) && !config.console()) {
            return false;
        }
        return permissions.has(sender, config.permission());
    }

    public List<CommandSpec> visibleTo(CommandSender sender) {
        return specs().stream().filter(spec -> canSee(sender, spec)).toList();
    }

    private int dispatch(CommandSpec spec, CommandContext<CommandSourceStack> ctx, String raw) {
        CommandSender sender = ctx.getSource().getSender();
        String label = ctx.getInput().split(" ", 2)[0];
        if (label.startsWith("/")) {
            label = label.substring(1);
        }
        execute(spec, sender, label, split(raw));
        return com.mojang.brigadier.Command.SINGLE_SUCCESS;
    }

    /** Shows the suggested next steps a failed command attached; set once the button service exists. */
    public void followUps(BiConsumer<CommandSender, List<Button>> renderer) {
        this.followUps = renderer;
    }

    /** Runs a command with every check applied. Also used by menus and chat buttons so a click cannot skip checks. */
    public boolean execute(CommandSpec spec, CommandSender sender, String label, String[] args) {
        CommandSettings config = settings(spec.id());
        CommandCall call = new CommandCall(sender, label, args, spec.usage(), messages, permissions, players,
                new CommandCall.Origin(spec, label, args));
        try {
            if (!canSee(sender, spec)) {
                if (!(sender instanceof Player) && config != null && !config.console()) {
                    throw new CommandFailure("command.player-only");
                }
                throw new CommandFailure(config != null && config.enabled() ? "command.no-permission" : "command.disabled");
            }
            if (spec.playerOnly() && !(sender instanceof Player)) {
                throw new CommandFailure("command.player-only");
            }
            if (sender instanceof Player player) {
                if (config.disabledWorlds().contains(player.getWorld().getName()) && !permissions.has(sender, "smpcore.bypass.world")) {
                    throw new CommandFailure("command.disabled-world");
                }
                checkCooldown(spec, config, player);
            }
            for (CommandGuard guard : guards) {
                CommandFailure denied = guard.check(sender, spec);
                if (denied != null) {
                    throw denied;
                }
            }
            spec.handler().execute(call);
            if (sender instanceof Player player && !config.cooldown().isZero()) {
                cooldowns.computeIfAbsent(spec.id(), k -> new ConcurrentHashMap<>())
                        .put(player.getUniqueId(), System.currentTimeMillis() + config.cooldown().toMillis());
            }
            if (config.log()) {
                audit.log(LogCategory.COMMANDS, sender.getName(), "/" + label + (args.length == 0 ? "" : " " + String.join(" ", args)), "");
            }
            return true;
        } catch (CommandFailure failure) {
            messages.send(sender, failure.key(), failure.resolvers());
            if (!failure.followUps().isEmpty()) {
                followUps.accept(sender, failure.followUps());
            }
            return false;
        } catch (RuntimeException e) {
            logger.log(Level.SEVERE, "Command /" + label + " failed", e);
            audit.log(LogCategory.ERRORS, sender.getName(), "/" + label, e.toString());
            messages.send(sender, "command.internal-error");
            return false;
        }
    }

    private void checkCooldown(CommandSpec spec, CommandSettings config, Player player) throws CommandFailure {
        if (config.cooldown().isZero() || permissions.has(player, COOLDOWN_BYPASS)) {
            return;
        }
        Map<UUID, Long> map = cooldowns.get(spec.id());
        Long until = map == null ? null : map.get(player.getUniqueId());
        long now = System.currentTimeMillis();
        if (until != null && until > now) {
            throw new CommandFailure("command.cooldown", Placeholder.unparsed("seconds",
                    String.valueOf(Durations.ceilSeconds(Duration.ofMillis(until - now)))));
        }
    }

    private CompletableFuture<Suggestions> suggest(CommandSpec spec, CommandContext<CommandSourceStack> ctx, SuggestionsBuilder builder) {
        CommandSender sender = ctx.getSource().getSender();
        String remaining = builder.getRemaining();
        String[] args = remaining.isEmpty() ? new String[]{""} : remaining.split(" ", -1);
        CommandCall call = new CommandCall(sender, spec.name(), args, spec.usage(), messages, permissions, players);
        String current = args[args.length - 1].toLowerCase(Locale.ROOT);
        int offset = builder.getStart() + remaining.length() - args[args.length - 1].length();
        SuggestionsBuilder at = builder.createOffset(offset);
        try {
            for (String option : spec.suggester().suggest(call)) {
                if (option.toLowerCase(Locale.ROOT).startsWith(current)) {
                    at.suggest(option);
                }
            }
        } catch (RuntimeException e) {
            logger.log(Level.FINE, "Suggestions for " + spec.id() + " failed", e);
        }
        return at.buildFuture();
    }

    public void clearCooldowns(UUID player) {
        cooldowns.values().forEach(map -> map.remove(player));
    }

    /** Re-sends the command tree so clients drop commands that were disabled or permissions that changed. */
    public void refreshClients() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.updateCommands();
        }
    }

    static String[] split(String raw) {
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? new String[0] : trimmed.split("\\s+");
    }
}
