package team.korscripterdev.smpcore.feature.teleport;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.scheduler.BukkitTask;
import team.korscripterdev.smpcore.api.combat.CombatStatus;
import team.korscripterdev.smpcore.api.economy.Currency;
import team.korscripterdev.smpcore.api.economy.Economy;
import team.korscripterdev.smpcore.api.teleport.Teleports;
import team.korscripterdev.smpcore.configuration.Durations;
import team.korscripterdev.smpcore.core.SMPCore;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

final class TeleportService implements Teleports, Listener {

    static final String BYPASS = "smpcore.teleport.bypass.";

    private record Pending(UUID player, Location origin, Supplier<Location> target, String category,
                           CompletableFuture<Boolean> result, BukkitTask[] task) {
    }

    private final SMPCore core;
    private final TeleportStore store;
    private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();
    private final Map<String, Map<UUID, Long>> cooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Location> back = new ConcurrentHashMap<>();
    private final Map<UUID, Location> deaths = new ConcurrentHashMap<>();
    private volatile TeleportSettings settings;

    TeleportService(SMPCore core, TeleportStore store, TeleportSettings settings) {
        this.core = core;
        this.store = store;
        this.settings = settings;
    }

    void settings(TeleportSettings settings) {
        this.settings = settings;
    }

    TeleportSettings settings() {
        return settings;
    }

    Optional<Location> back(UUID player) {
        return Optional.ofNullable(back.get(player));
    }

    Optional<Location> death(UUID player) {
        return Optional.ofNullable(deaths.get(player));
    }

    long cooldownSeconds(UUID player, String category) {
        Map<UUID, Long> map = cooldowns.get(category);
        Long until = map == null ? null : map.get(player);
        long now = System.currentTimeMillis();
        return until == null || until <= now ? 0 : Durations.ceilSeconds(Duration.ofMillis(until - now));
    }

    @Override
    public CompletableFuture<Boolean> teleport(Player player, Location target, String category) {
        Location fixed = target.clone();
        return teleport(player, () -> fixed, category);
    }

    @Override
    public boolean hasPending(Player player) {
        return pending.containsKey(player.getUniqueId());
    }

    @Override
    public void cancel(Player player) {
        Pending existing = pending.remove(player.getUniqueId());
        if (existing != null) {
            if (existing.task()[0] != null) {
                existing.task()[0].cancel();
            }
            existing.result().complete(false);
        }
    }

    CompletableFuture<Boolean> teleport(Player player, Supplier<Location> target, String category) {
        TeleportSettings s = settings;
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        Location destination = target.get();
        if (destination == null || destination.getWorld() == null) {
            return fail(player, result, "teleport.no-destination");
        }
        if ((s.disabledWorlds().contains(player.getWorld().getName()) || s.disabledWorlds().contains(destination.getWorld().getName()))
                && !has(player, "world")) {
            return fail(player, result, "teleport.disabled-world");
        }
        if (s.blockInCombat() && !has(player, "combat")) {
            Optional<CombatStatus> combat = core.services().get(CombatStatus.class);
            if (combat.isPresent() && combat.get().inCombat(player.getUniqueId())) {
                return fail(player, result, "teleport.in-combat");
            }
        }
        long remaining = cooldownSeconds(player.getUniqueId(), category);
        if (remaining > 0 && !has(player, "cooldown")) {
            core.messages().send(player, "teleport.cooldown", Placeholder.unparsed("seconds", String.valueOf(remaining)));
            result.complete(false);
            return result;
        }
        cancel(player);
        long warmupTicks = has(player, "warmup") ? 0 : s.warmup().toMillis() / 50;
        BukkitTask[] task = new BukkitTask[1];
        Pending entry = new Pending(player.getUniqueId(), player.getLocation().clone(), target, category, result, task);
        if (warmupTicks <= 0) {
            execute(player, entry);
            return result;
        }
        pending.put(player.getUniqueId(), entry);
        long[] left = {Durations.ceilSeconds(s.warmup())};
        core.messages().send(player, "teleport.warmup", Placeholder.unparsed("seconds", String.valueOf(left[0])));
        task[0] = Bukkit.getScheduler().runTaskTimer(core.plugin(), () -> {
            if (pending.get(player.getUniqueId()) != entry) {
                task[0].cancel();
                return;
            }
            if (left[0] <= 0) {
                task[0].cancel();
                pending.remove(player.getUniqueId());
                execute(player, entry);
                return;
            }
            core.messages().actionBar(player, "teleport.countdown", Placeholder.unparsed("seconds", String.valueOf(left[0])));
            left[0]--;
        }, 0L, 20L);
        return result;
    }

    private void execute(Player player, Pending entry) {
        if (!player.isOnline()) {
            entry.result().complete(false);
            return;
        }
        Location requested = entry.target().get();
        if (requested == null || requested.getWorld() == null) {
            fail(player, entry.result(), "teleport.no-destination");
            return;
        }
        requested.getWorld().getChunkAtAsync(requested).thenRun(() -> core.sync(() -> {
            TeleportSettings s = settings;
            Location destination = s.safeLanding() ? SafeLocations.findSafe(requested, s.safeSearchRadius()) : requested;
            if (destination == null) {
                fail(player, entry.result(), "teleport.unsafe");
                return;
            }
            charge(player, entry.category()).thenAccept(charged -> core.sync(() -> {
                if (!charged.success()) {
                    entry.result().complete(false);
                    return;
                }
                Location from = player.getLocation().clone();
                player.teleportAsync(destination, PlayerTeleportEvent.TeleportCause.PLUGIN).thenAccept(success -> core.sync(() -> {
                    if (success) {
                        back.put(player.getUniqueId(), from);
                        Duration cooldown = settings.cooldowns().getOrDefault(entry.category(), Duration.ZERO);
                        if (!cooldown.isZero()) {
                            cooldowns.computeIfAbsent(entry.category(), k -> new ConcurrentHashMap<>())
                                    .put(player.getUniqueId(), System.currentTimeMillis() + cooldown.toMillis());
                        }
                        store.record(player.getUniqueId(), entry.category(), from, destination, settings.historyLimit());
                        if (destination != requested && !destination.getBlock().equals(requested.getBlock())) {
                            core.messages().send(player, "teleport.adjusted");
                        }
                    } else {
                        charged.refund().run();
                        core.messages().send(player, "teleport.failed");
                    }
                    entry.result().complete(success);
                }));
            }));
        }));
    }

    private record Charge(boolean success, Runnable refund) {
    }

    private CompletableFuture<Charge> charge(Player player, String category) {
        String raw = settings.costs().getOrDefault(category, "0");
        Optional<Economy> economy = core.services().get(Economy.class);
        if (raw.equals("0") || economy.isEmpty() || has(player, "cost")) {
            return CompletableFuture.completedFuture(new Charge(true, () -> {}));
        }
        Currency currency = economy.get().defaultCurrency();
        long cost = currency.parse(raw);
        if (cost <= 0) {
            return CompletableFuture.completedFuture(new Charge(true, () -> {}));
        }
        UUID uuid = player.getUniqueId();
        return economy.get().withdraw(uuid, currency, cost, player.getName(), "teleport " + category).thenApply(result -> {
            if (!result.success()) {
                core.sync(() -> core.messages().send(player, "teleport.cannot-afford",
                        Placeholder.unparsed("amount", currency.format(cost)), Placeholder.unparsed("balance", currency.format(result.balance()))));
                return new Charge(false, () -> {});
            }
            core.sync(() -> core.messages().send(player, "teleport.charged", Placeholder.unparsed("amount", currency.format(cost))));
            return new Charge(true, () -> economy.get().deposit(uuid, currency, cost, "server", "teleport refund"));
        });
    }

    String costText(String category) {
        String raw = settings.costs().getOrDefault(category, "0");
        Optional<Economy> economy = core.services().get(Economy.class);
        if (economy.isEmpty()) {
            return "0";
        }
        long cost = economy.get().defaultCurrency().parse(raw);
        return cost <= 0 ? "0" : economy.get().defaultCurrency().format(cost);
    }

    private boolean has(Player player, String bypass) {
        return core.permissions().has(player, BYPASS + bypass);
    }

    private CompletableFuture<Boolean> fail(Player player, CompletableFuture<Boolean> result, String key) {
        core.messages().send(player, key);
        result.complete(false);
        return result;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (pending.isEmpty() || !settings.cancelOnMove() || !event.hasChangedBlock()) {
            return;
        }
        Pending entry = pending.get(event.getPlayer().getUniqueId());
        if (entry != null) {
            cancel(event.getPlayer());
            core.messages().send(event.getPlayer(), "teleport.cancelled-move");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (pending.isEmpty() || !settings.cancelOnDamage() || !(event.getEntity() instanceof Player player)) {
            return;
        }
        if (pending.containsKey(player.getUniqueId())) {
            cancel(player);
            core.messages().send(player, "teleport.cancelled-damage");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getPlayer();
        cancel(player);
        if (settings.backOnDeath() && !settings.backIgnoredWorlds().contains(player.getWorld().getName())) {
            deaths.put(player.getUniqueId(), player.getLocation().clone());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        cancel(event.getPlayer());
    }

    void shutdown() {
        for (UUID uuid : pending.keySet()) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
                cancel(player);
            }
        }
        pending.clear();
    }
}
