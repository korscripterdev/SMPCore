package team.korscripterdev.smpcore.feature.killlog;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.permissions.PermissionDefault;
import team.korscripterdev.smpcore.command.CommandCall;
import team.korscripterdev.smpcore.command.CommandFailure;
import team.korscripterdev.smpcore.command.Suggester;
import team.korscripterdev.smpcore.configuration.SettingsReader;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.interactive.Button;
import team.korscripterdev.smpcore.interactive.ButtonGroup;
import team.korscripterdev.smpcore.interactive.ButtonRole;
import team.korscripterdev.smpcore.module.Declarations;
import team.korscripterdev.smpcore.module.ModuleContext;
import team.korscripterdev.smpcore.module.SmpModule;
import team.korscripterdev.smpcore.placeholder.AsyncValues;
import team.korscripterdev.smpcore.placeholder.PlaceholderNumbers;
import team.korscripterdev.smpcore.placeholder.PlaceholderRegistry;
import team.korscripterdev.smpcore.player.KnownPlayer;
import team.korscripterdev.smpcore.storage.Migration;
import team.korscripterdev.smpcore.util.Times;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Death messages written per reader's language, with the killer's weapon and health, kill and death statistics,
 * kill streaks, and a guard against farming kills on the same player.
 */
public final class KillLogModule implements SmpModule, Listener {

    public static final String ID = "killlog";
    static final String P = "smpcore.killlog.";

    /** Damage causes that have their own message; anything else uses killlog.cause.generic. */
    static final Set<String> CAUSES = Set.of("fall", "drowning", "lava", "fire", "fire-tick", "void", "suffocation", "starvation",
            "lightning", "block-explosion", "entity-explosion", "magic", "poison", "wither", "freeze", "contact", "hot-floor",
            "falling-block", "cramming", "fly-into-wall", "sonic-boom", "thorns", "dragon-breath", "kill");

    record Settings(boolean messages, int radius, boolean showWeapon, boolean showHealth, Duration repeatWindow,
                    List<Integer> streakMilestones, int logSize) {
        static Settings read(SettingsReader r) {
            List<Integer> milestones = r.strings("streaks.milestones", List.of("5", "10", "15", "20", "25", "50")).stream()
                    .map(value -> {
                        try {
                            return Integer.parseInt(value.trim());
                        } catch (NumberFormatException e) {
                            r.problems().add("streaks.milestones: '" + value + "' is not a number");
                            return null;
                        }
                    }).filter(java.util.Objects::nonNull).filter(n -> n > 0).toList();
            return new Settings(r.bool("messages.enabled", true), r.integer("messages.radius", 0, 0, 100_000),
                    r.bool("messages.weapon", true), r.bool("messages.killer-health", true),
                    r.duration("anti-farm.window", Duration.ofMinutes(5), Duration.ZERO, Duration.ofDays(1)),
                    milestones, r.integer("log-size", 10, 1, 50));
        }
    }

    private final SMPCore core;
    private final Map<UUID, Integer> streaks = new ConcurrentHashMap<>();
    /** Last counted kill time per killer and victim pair, for the anti-farm window. */
    private final Map<String, Long> lastKill = new ConcurrentHashMap<>();
    private volatile KillStore store;
    private volatile Settings settings;

    public KillLogModule(SMPCore core) {
        this.core = core;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public List<Migration> migrations() {
        return KillStore.MIGRATIONS;
    }

    @Override
    public void declare(Declarations d) {
        Suggester known = call -> call.size() <= 1 ? List.copyOf(core.players().names()) : List.of();
        d.command("killstats", "ks").feature("stats").permission(P + "stats").usage("[{player}]").handler(this::stats).suggest(known);
        d.command("killlog", "kl").feature("log").permission(P + "log").usage("[{player}]").handler(this::log).suggest(known);
        d.command("killtop", "ktop").feature("top").permission(P + "top").handler(this::top);

        d.feature("messages").setting("messages.enabled");
        d.feature("localized").setting("messages.enabled");
        d.feature("player-kill").setting("messages.enabled");
        d.feature("projectile-kill").setting("messages.enabled");
        d.feature("mob-kill").setting("messages.enabled");
        d.feature("cause-messages").setting("messages.enabled").unitTested();
        d.feature("weapon").setting("messages.weapon");
        d.feature("killer-health").setting("messages.killer-health");
        d.feature("radius").setting("messages.radius");
        d.feature("stats").permission(P + "stats").command("killstats").unitTested();
        d.feature("log").permission(P + "log").command("killlog").unitTested();
        d.feature("top").permission(P + "top").command("killtop").unitTested();
        d.feature("streaks").setting("streaks.milestones");
        d.feature("best-streak").command("killstats").unitTested();
        d.feature("anti-farm").setting("anti-farm.window").unitTested();

        d.permission(P + "stats", PermissionDefault.TRUE, "stats");
        d.permission(P + "log", PermissionDefault.TRUE, "log");
        d.permission(P + "top", PermissionDefault.TRUE, "top");
        d.feature("placeholder-kills").integration("PlaceholderAPI");
        d.feature("placeholder-deaths").integration("PlaceholderAPI");
        d.feature("placeholder-best-streak").integration("PlaceholderAPI");
        d.feature("placeholder-ratio").integration("PlaceholderAPI");
        d.feature("placeholder-streak").integration("PlaceholderAPI");
    }

    @Override
    public void enable(ModuleContext context) {
        registerPlaceholders(context);
        settings = Settings.read(context.settings());
        store = new KillStore(core.database());
        context.listen(this);
    }

    @Override
    public void reload(ModuleContext context) {
        settings = Settings.read(context.settings());
    }

    static String causeKey(String enumName) {
        String key = enumName.toLowerCase(Locale.ROOT).replace('_', '-');
        return CAUSES.contains(key) ? key : "generic";
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent event) {
        Player victim = event.getPlayer();
        Settings s = settings;
        Player killer = victim.getKiller();
        EntityDamageEvent last = victim.getLastDamageCause();
        Entity damager = last instanceof EntityDamageByEntityEvent byEntity ? byEntity.getDamager() : null;
        boolean projectile = damager instanceof Projectile;
        if (projectile && ((Projectile) damager).getShooter() instanceof Entity shooter) {
            damager = shooter;
        }

        String key;
        TagResolver[] resolvers;
        if (killer != null && !killer.equals(victim)) {
            ItemStack weapon = killer.getInventory().getItemInMainHand();
            Component weaponName = !s.showWeapon() || weapon.getType().isAir() ? null : weapon.displayName();
            String base = projectile ? "killlog.shot" : "killlog.slain";
            key = weaponName == null ? base : base + "-weapon";
            if (s.showHealth()) {
                key += "-health";
            }
            resolvers = new TagResolver[]{
                    Placeholder.unparsed("player", victim.getName()),
                    Placeholder.unparsed("killer", killer.getName()),
                    Placeholder.component("weapon", weaponName == null ? Component.empty() : weaponName),
                    Placeholder.unparsed("health", String.format(Locale.ROOT, "%.1f", killer.getHealth() / 2.0))};
            recordKill(victim, killer, weapon.getType().isAir() ? null : weapon.getType().name());
        } else if (damager != null && !(damager instanceof Player)) {
            key = "killlog.mob";
            resolvers = new TagResolver[]{Placeholder.unparsed("player", victim.getName()), Placeholder.component("mob", damager.name())};
        } else {
            String cause = last == null ? "generic" : causeKey(last.getCause().name());
            key = "killlog.cause." + cause;
            resolvers = new TagResolver[]{Placeholder.unparsed("player", victim.getName())};
        }
        store.death(victim.getUniqueId());
        streaks.remove(victim.getUniqueId());

        if (!s.messages()) {
            return;
        }
        event.deathMessage(null);
        Location at = victim.getLocation();
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (s.radius() > 0 && (!viewer.getWorld().equals(at.getWorld()) || viewer.getLocation().distanceSquared(at) > (double) s.radius() * s.radius())
                    && !viewer.equals(victim) && !viewer.equals(killer)) {
                continue;
            }
            core.messages().send(viewer, key, resolvers);
        }
        core.messages().send(Bukkit.getConsoleSender(), key, resolvers);
    }

    private void recordKill(Player victim, Player killer, String weapon) {
        long now = System.currentTimeMillis();
        String pair = killer.getUniqueId() + ">" + victim.getUniqueId();
        Long previous = lastKill.get(pair);
        boolean counted = previous == null || now - previous >= settings.repeatWindow().toMillis();
        int streak = streaks.getOrDefault(killer.getUniqueId(), 0);
        if (counted) {
            lastKill.put(pair, now);
            streak = streaks.merge(killer.getUniqueId(), 1, Integer::sum);
            if (settings.streakMilestones().contains(streak)) {
                for (Player viewer : Bukkit.getOnlinePlayers()) {
                    core.messages().send(viewer, "killlog.streak", Placeholder.unparsed("player", killer.getName()),
                            Placeholder.unparsed("count", String.valueOf(streak)));
                }
            }
        } else {
            core.messages().send(killer, "killlog.not-counted", Placeholder.unparsed("player", victim.getName()));
        }
        Location at = victim.getLocation();
        store.kill(new KillStore.Entry(killer.getUniqueId(), victim.getUniqueId(), weapon, at.getWorld().getName(),
                at.getBlockX(), at.getBlockY(), at.getBlockZ(), now, counted), streak);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        streaks.remove(event.getPlayer().getUniqueId());
        String prefix = event.getPlayer().getUniqueId() + ">";
        long cutoff = System.currentTimeMillis() - settings.repeatWindow().toMillis();
        lastKill.entrySet().removeIf(e -> e.getKey().startsWith(prefix) && e.getValue() < cutoff);
    }

    // commands

    private KnownPlayer target(CommandCall call) throws CommandFailure {
        if (call.size() >= 1) {
            return call.known(0);
        }
        Player player = call.player();
        return core.players().byId(player.getUniqueId()).orElseThrow(call::usage);
    }

    private String name(UUID uuid) {
        return core.players().byId(uuid).map(KnownPlayer::name).orElse(uuid.toString().substring(0, 8));
    }

    private void stats(CommandCall call) throws CommandFailure {
        KnownPlayer target = target(call);
        store.stats(target.uuid()).thenAccept(stats -> core.sync(() -> {
            call.reply("killlog.stats",
                Placeholder.unparsed("player", target.name()),
                Placeholder.unparsed("kills", String.valueOf(stats.kills())),
                Placeholder.unparsed("deaths", String.valueOf(stats.deaths())),
                Placeholder.unparsed("ratio", String.format(Locale.ROOT, "%.2f", stats.ratio())),
                Placeholder.unparsed("best", String.valueOf(stats.bestStreak())),
                Placeholder.unparsed("streak", String.valueOf(streaks.getOrDefault(target.uuid(), 0))));
            core.interactions().sendRow(call.sender(), ID,
                    Button.run(ButtonRole.INFO, "interactive.button.history", "killlog", target.name()).group(ButtonGroup.DETAILS),
                    Button.run(ButtonRole.INFO, "interactive.button.ranking", "killtop").group(ButtonGroup.DETAILS).optional());
        }));
    }

    private void log(CommandCall call) throws CommandFailure {
        KnownPlayer target = target(call);
        store.recent(target.uuid(), settings.logSize()).thenAccept(entries -> core.sync(() -> {
            if (entries.isEmpty()) {
                call.reply("killlog.log-empty", Placeholder.unparsed("player", target.name()));
                return;
            }
            call.reply("killlog.log-header", Placeholder.unparsed("player", target.name()));
            for (KillStore.Entry entry : entries) {
                call.reply(entry.counted() ? "killlog.log-line" : "killlog.log-line-repeat",
                        Placeholder.unparsed("killer", name(entry.killer())),
                        Placeholder.unparsed("victim", name(entry.victim())),
                        Placeholder.unparsed("weapon", entry.weapon() == null ? "-" : entry.weapon().toLowerCase(Locale.ROOT)),
                        Placeholder.unparsed("date", Times.date(entry.time())),
                        Placeholder.unparsed("world", entry.world()),
                        Placeholder.unparsed("x", String.valueOf(entry.x())),
                        Placeholder.unparsed("y", String.valueOf(entry.y())),
                        Placeholder.unparsed("z", String.valueOf(entry.z())));
            }
        }));
    }

    private void top(CommandCall call) {
        store.top(10).thenAccept(top -> core.sync(() -> {
            if (top.isEmpty()) {
                call.reply("killlog.top-empty");
                return;
            }
            call.reply("killlog.top-header");
            int rank = 1;
            for (KillStore.Top row : top) {
                String player = name(row.uuid());
                call.sender().sendMessage(core.interactions().link(call.sender(), ID, core.messages().render(call.sender(), "killlog.top-line",
                                Placeholder.unparsed("rank", String.valueOf(rank++)), Placeholder.unparsed("player", player),
                                Placeholder.unparsed("kills", String.valueOf(row.kills())), Placeholder.unparsed("deaths", String.valueOf(row.deaths()))),
                        Button.run(ButtonRole.INFO, "interactive.button.details", "killstats", player).group(ButtonGroup.DETAILS)));
            }
        }));
    }

    private void registerPlaceholders(ModuleContext context) {
        PlaceholderRegistry r = core.placeholders();
        AsyncValues<UUID, KillStore.Stats> stats = new AsyncValues<>(uuid -> store.stats(uuid), r::refreshMillis);
        statPlaceholder(context, stats, "killlog_kills", "placeholder-kills", s -> String.valueOf(s.kills()));
        statPlaceholder(context, stats, "killlog_deaths", "placeholder-deaths", s -> String.valueOf(s.deaths()));
        statPlaceholder(context, stats, "killlog_best_streak", "placeholder-best-streak", s -> String.valueOf(s.bestStreak()));
        statPlaceholder(context, stats, "killlog_ratio", "placeholder-ratio", s -> PlaceholderNumbers.ratio(s.kills(), s.deaths()));
        context.onClose(r.register(ID, "killlog_streak", "placeholder-streak",
                (p, a) -> String.valueOf(streaks.getOrDefault(p.getUniqueId(), 0))));
    }

    private void statPlaceholder(ModuleContext context, AsyncValues<UUID, KillStore.Stats> stats, String name, String feature,
                                 java.util.function.Function<KillStore.Stats, String> form) {
        PlaceholderRegistry r = core.placeholders();
        context.onClose(r.register(ID, name, feature, (p, a) -> {
            KillStore.Stats s = stats.get(p.getUniqueId());
            return s == null ? r.loading(p) : form.apply(s);
        }));
    }
}
