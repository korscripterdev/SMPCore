package team.korscripterdev.smpcore.feature.combat;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.bukkit.projectiles.ProjectileSource;
import team.korscripterdev.smpcore.audit.LogCategory;
import team.korscripterdev.smpcore.command.CommandSpec;
import team.korscripterdev.smpcore.core.SMPCore;

import java.util.ArrayList;
import java.util.List;

final class CombatListener implements Listener {

    private final SMPCore core;
    private final CombatModule module;
    private final CombatService service;

    CombatListener(SMPCore core, CombatModule module) {
        this.core = core;
        this.module = module;
        this.service = module.service();
    }

    /** The player responsible for damage: the attacker itself, a projectile's shooter, a lingering potion's thrower or TNT's igniter. */
    static Player responsible(Entity damager) {
        if (damager instanceof Player player) {
            return player;
        }
        if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Player shooter) {
            return shooter;
        }
        if (damager instanceof AreaEffectCloud cloud) {
            ProjectileSource source = cloud.getSource();
            if (source instanceof Player player) {
                return player;
            }
        }
        if (damager instanceof TNTPrimed tnt && tnt.getSource() instanceof Player player) {
            return player;
        }
        return null;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) {
            return;
        }
        CombatSettings settings = module.settings();
        Player attacker = responsible(event.getDamager());
        if (attacker == null) {
            if (settings.tagOnMobDamage() && event.getDamager() instanceof Monster) {
                service.tag(victim, null);
            }
            return;
        }
        if (attacker.equals(victim)) {
            return;
        }
        if (settings.zonesBlockPvp() && (service.zoneAt(victim.getLocation()) != null || service.zoneAt(attacker.getLocation()) != null)
                && !core.permissions().has(attacker, CombatModule.P + "bypass.zone")) {
            event.setCancelled(true);
            core.messages().actionBar(attacker, "combat.zone-no-pvp");
            return;
        }
        if (!service.pvpEnabled(attacker.getUniqueId()) || !service.pvpEnabled(victim.getUniqueId())) {
            event.setCancelled(true);
            core.messages().actionBar(attacker, service.pvpEnabled(attacker.getUniqueId()) ? "combat.pvp-target-off" : "combat.pvp-self-off",
                    Placeholder.unparsed("player", victim.getName()));
            return;
        }
        if (settings.tagAttacker()) {
            service.tag(attacker, victim.getUniqueId());
        }
        if (settings.tagVictim()) {
            service.tag(victim, attacker.getUniqueId());
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        service.untag(event.getPlayer(), false);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        service.loadPvp(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onKick(PlayerKickEvent event) {
        service.kicked(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        boolean kicked = service.wasKicked(player.getUniqueId());
        if (service.inCombat(player.getUniqueId()) && !(kicked && module.settings().ignoreKicks())
                && !core.permissions().has(player, CombatModule.P + "bypass.logout")) {
            CombatSettings settings = module.settings();
            module.store().count(player.getUniqueId(), true);
            core.audit().log(LogCategory.COMBAT, player.getName(), "logged out in combat", settings.killOnLogout() ? "killed" : "");
            if (settings.killOnLogout()) {
                player.setHealth(0);
            }
            if (settings.broadcastLogout()) {
                for (Player other : Bukkit.getOnlinePlayers()) {
                    if (!other.equals(player)) {
                        core.messages().send(other, "combat.logout-broadcast", Placeholder.unparsed("player", player.getName()));
                    }
                }
            }
        }
        service.forget(player.getUniqueId());
        module.wall().forget(player.getUniqueId());
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();
        if (!service.inCombat(player.getUniqueId()) || core.permissions().has(player, CombatModule.P + "bypass.commands")) {
            return;
        }
        String message = event.getMessage();
        String label = message.substring(1).split(" ", 2)[0];
        if (label.isEmpty()) {
            return;
        }
        if (!module.settings().commands().allowed(labelsOf(label), node -> core.permissions().has(player, node))) {
            event.setCancelled(true);
            core.messages().send(player, "combat.command-blocked", Placeholder.unparsed("command", "/" + label),
                    Placeholder.unparsed("seconds", String.valueOf(service.remainingSeconds(player.getUniqueId()))));
        }
    }

    /** The typed label, followed by the other labels of the same SMPCore command if it is one. */
    private List<String> labelsOf(String typed) {
        List<String> labels = new ArrayList<>();
        labels.add(typed);
        String plain = CommandPolicy.normalise(typed);
        for (CommandSpec spec : core.commands().specs()) {
            List<String> own = core.commands().settings(spec.id()).labels();
            if (own.contains(plain)) {
                labels.addAll(own);
                labels.add(spec.name());
                break;
            }
        }
        return labels;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (!event.hasChangedBlock() || !module.settings().zonesBlockEntry()) {
            return;
        }
        Player player = event.getPlayer();
        if (!service.inCombat(player.getUniqueId()) || core.permissions().has(player, CombatModule.P + "bypass.zone")) {
            return;
        }
        // Only stepping in from outside is stopped. A player already inside can always move and leave.
        if (service.zoneAt(event.getFrom()) == null && service.zoneAt(event.getTo()) != null) {
            Location back = event.getFrom().clone();
            back.setYaw(event.getTo().getYaw());
            back.setPitch(event.getTo().getPitch());
            event.setTo(back);
            core.messages().actionBar(player, "combat.zone-blocked",
                    Placeholder.unparsed("seconds", String.valueOf(service.remainingSeconds(player.getUniqueId()))));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        if (!service.inCombat(player.getUniqueId())) {
            return;
        }
        CombatSettings settings = module.settings();
        PlayerTeleportEvent.TeleportCause cause = event.getCause();
        boolean pearl = cause == PlayerTeleportEvent.TeleportCause.ENDER_PEARL;
        boolean chorus = cause == PlayerTeleportEvent.TeleportCause.CONSUMABLE_EFFECT;
        if (settings.zonesBlockEntry() && service.zoneAt(event.getTo()) != null && service.zoneAt(event.getFrom()) == null
                && !core.permissions().has(player, CombatModule.P + "bypass.zone")) {
            event.setCancelled(true);
            core.messages().actionBar(player, "combat.zone-blocked",
                    Placeholder.unparsed("seconds", String.valueOf(service.remainingSeconds(player.getUniqueId()))));
            return;
        }
        boolean commandOrPlugin = cause == PlayerTeleportEvent.TeleportCause.COMMAND || cause == PlayerTeleportEvent.TeleportCause.PLUGIN;
        if (settings.blockTeleports() && commandOrPlugin && !core.permissions().has(player, CombatModule.P + "bypass.teleport")) {
            event.setCancelled(true);
            core.messages().send(player, "combat.teleport-blocked");
        } else if (pearl && settings.blockEnderPearls() || chorus && settings.blockChorusFruit()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPearl(ProjectileLaunchEvent event) {
        if (module.settings().blockEnderPearls() && event.getEntity().getShooter() instanceof Player player
                && event.getEntity() instanceof org.bukkit.entity.EnderPearl && service.inCombat(player.getUniqueId())) {
            event.setCancelled(true);
            core.messages().actionBar(player, "combat.item-blocked");
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent event) {
        if (module.settings().blockChorusFruit() && event.getItem().getType() == Material.CHORUS_FRUIT
                && service.inCombat(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
            core.messages().actionBar(event.getPlayer(), "combat.item-blocked");
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFlight(PlayerToggleFlightEvent event) {
        if (event.isFlying() && module.settings().blockFlight() && service.inCombat(event.getPlayer().getUniqueId())
                && !core.permissions().has(event.getPlayer(), CombatModule.P + "bypass.flight")) {
            event.setCancelled(true);
            core.messages().actionBar(event.getPlayer(), "combat.flight-blocked");
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onGlide(EntityToggleGlideEvent event) {
        if (event.isGliding() && module.settings().blockElytra() && event.getEntity() instanceof Player player
                && service.inCombat(player.getUniqueId())) {
            event.setCancelled(true);
            core.messages().actionBar(player, "combat.flight-blocked");
        }
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        module.wall().forget(event.getPlayer().getUniqueId());
    }
}
