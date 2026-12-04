package team.korscripterdev.smpcore.feature.combat;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import team.korscripterdev.smpcore.api.combat.CombatStatus;
import team.korscripterdev.smpcore.core.SMPCore;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Combat tags, PvP choices and safe zones. Main thread only, except the read-only {@link CombatStatus} methods.
 */
final class CombatService implements CombatStatus {

    record Tag(long until, UUID opponent, long duration) {
    }

    private final SMPCore core;
    private final CombatModule module;
    private final Map<UUID, Tag> tags = new ConcurrentHashMap<>();
    private final Map<UUID, BossBar> bars = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> pvp = new ConcurrentHashMap<>();
    private final Map<UUID, Long> pvpChanged = new ConcurrentHashMap<>();
    private final Map<String, CombatZone> zones = new ConcurrentHashMap<>();
    private final Set<UUID> kicked = ConcurrentHashMap.newKeySet();

    CombatService(SMPCore core, CombatModule module) {
        this.core = core;
        this.module = module;
    }

    // tags

    @Override
    public boolean inCombat(UUID player) {
        Tag tag = tags.get(player);
        return tag != null && tag.until() > System.currentTimeMillis();
    }

    @Override
    public long remainingSeconds(UUID player) {
        Tag tag = tags.get(player);
        if (tag == null) {
            return 0;
        }
        long left = tag.until() - System.currentTimeMillis();
        return left <= 0 ? 0 : (left + 999) / 1000;
    }

    Optional<Tag> tag(UUID player) {
        return Optional.ofNullable(tags.get(player)).filter(t -> t.until() > System.currentTimeMillis());
    }

    Collection<UUID> tagged() {
        return List.copyOf(tags.keySet());
    }

    boolean exempt(Player player) {
        CombatSettings settings = module.settings();
        return core.permissions().has(player, CombatModule.P + "bypass.tag")
                || settings.disabledWorlds().contains(player.getWorld().getName())
                || settings.ignoreCreative() && (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR);
    }

    /** Tags or re-tags a player. Returns false when the player is exempt. */
    boolean tag(Player player, UUID opponent) {
        if (exempt(player)) {
            return false;
        }
        long duration = module.settings().duration().toMillis();
        Tag previous = tags.put(player.getUniqueId(), new Tag(System.currentTimeMillis() + duration, opponent, duration));
        if (previous == null || previous.until() <= System.currentTimeMillis()) {
            module.store().count(player.getUniqueId(), false);
            if (module.settings().chatMessages()) {
                core.messages().send(player, "combat.tagged", Placeholder.unparsed("seconds", String.valueOf(remainingSeconds(player.getUniqueId()))));
            }
            if (module.settings().blockFlight() && player.isFlying() && player.getGameMode() == GameMode.SURVIVAL) {
                player.setFlying(false);
            }
            if (module.settings().blockElytra() && player.isGliding()) {
                player.setGliding(false);
            }
        }
        show(player);
        return true;
    }

    void untag(Player player, boolean announce) {
        Tag removed = tags.remove(player.getUniqueId());
        hide(player);
        module.wall().clear(player);
        if (removed != null && announce && module.settings().chatMessages()) {
            core.messages().send(player, "combat.untagged");
        }
    }

    void forget(UUID uuid) {
        tags.remove(uuid);
        bars.remove(uuid);
        kicked.remove(uuid);
        pvp.remove(uuid);
    }

    /** Called every second: updates the countdown and ends expired tags. */
    void tick() {
        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, Tag> entry : tags.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player == null) {
                tags.remove(entry.getKey());
                continue;
            }
            if (entry.getValue().until() <= now) {
                untag(player, true);
            } else {
                show(player);
            }
        }
    }

    private void show(Player player) {
        CombatSettings settings = module.settings();
        Tag tag = tags.get(player.getUniqueId());
        if (tag == null) {
            return;
        }
        long seconds = remainingSeconds(player.getUniqueId());
        if (settings.actionBar()) {
            core.messages().actionBar(player, "combat.actionbar", Placeholder.unparsed("seconds", String.valueOf(seconds)));
        }
        if (settings.bossBar()) {
            float progress = Math.max(0f, Math.min(1f, (tag.until() - System.currentTimeMillis()) / (float) tag.duration()));
            BossBar bar = bars.computeIfAbsent(player.getUniqueId(), id -> BossBar.bossBar(
                    core.messages().render(player, "combat.bossbar", Placeholder.unparsed("seconds", String.valueOf(seconds))),
                    progress, BossBar.Color.RED, BossBar.Overlay.PROGRESS));
            bar.name(core.messages().render(player, "combat.bossbar", Placeholder.unparsed("seconds", String.valueOf(seconds))));
            bar.progress(progress);
            player.showBossBar(bar);
        }
    }

    private void hide(Player player) {
        BossBar bar = bars.remove(player.getUniqueId());
        if (bar != null) {
            player.hideBossBar(bar);
        }
    }

    void clearAll() {
        for (UUID uuid : List.copyOf(tags.keySet())) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
                untag(player, false);
            }
        }
        tags.clear();
        bars.clear();
    }

    void kicked(UUID uuid) {
        kicked.add(uuid);
    }

    boolean wasKicked(UUID uuid) {
        return kicked.remove(uuid);
    }

    // PvP choice

    void loadPvp(UUID uuid) {
        module.store().pvp(uuid).thenAccept(value -> {
            if (value != null) {
                pvp.put(uuid, value);
            }
        });
    }

    boolean pvpEnabled(UUID uuid) {
        if (!module.settings().pvpToggle()) {
            return true;
        }
        return pvp.getOrDefault(uuid, module.settings().pvpDefault());
    }

    long pvpCooldownSeconds(UUID uuid) {
        Long changed = pvpChanged.get(uuid);
        if (changed == null) {
            return 0;
        }
        long left = changed + module.settings().pvpToggleCooldown().toMillis() - System.currentTimeMillis();
        return left <= 0 ? 0 : (left + 999) / 1000;
    }

    void setPvp(UUID uuid, boolean enabled) {
        pvp.put(uuid, enabled);
        pvpChanged.put(uuid, System.currentTimeMillis());
        module.store().savePvp(uuid, enabled);
    }

    // zones

    void loadZones() {
        module.store().zones().thenAccept(list -> core.sync(() -> {
            zones.clear();
            list.forEach(zone -> zones.put(zone.key(), zone));
        }));
    }

    Collection<CombatZone> zones() {
        List<CombatZone> list = new ArrayList<>(zones.values());
        list.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
        return list;
    }

    CombatZone zone(String name) {
        return zones.get(name.toLowerCase(java.util.Locale.ROOT));
    }

    void putZone(CombatZone zone) {
        zones.put(zone.key(), zone);
        module.store().saveZone(zone);
    }

    boolean removeZone(String name) {
        CombatZone removed = zones.remove(name.toLowerCase(java.util.Locale.ROOT));
        if (removed != null) {
            module.store().deleteZone(removed.key());
        }
        return removed != null;
    }

    CombatZone zoneAt(Location location) {
        if (!module.settings().zonesEnabled()) {
            return null;
        }
        for (CombatZone zone : zones.values()) {
            if (zone.contains(location)) {
                return zone;
            }
        }
        return null;
    }
}
