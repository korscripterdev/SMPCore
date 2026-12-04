package team.korscripterdev.smpcore.feature.welcome;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.permissions.PermissionDefault;
import team.korscripterdev.smpcore.api.economy.Currency;
import team.korscripterdev.smpcore.api.economy.Economy;
import team.korscripterdev.smpcore.audit.LogCategory;
import team.korscripterdev.smpcore.command.CommandCall;
import team.korscripterdev.smpcore.command.CommandFailure;
import team.korscripterdev.smpcore.configuration.Durations;
import team.korscripterdev.smpcore.configuration.SettingsReader;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.module.Declarations;
import team.korscripterdev.smpcore.module.ModuleContext;
import team.korscripterdev.smpcore.module.SmpModule;
import team.korscripterdev.smpcore.player.PlayerDirectory;
import team.korscripterdev.smpcore.storage.Migration;

import java.sql.PreparedStatement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Join and leave messages in each reader's language, a first-join welcome with a starter kit given exactly once,
 * a message of the day and a welcome back after a long absence.
 */
public final class WelcomeModule implements SmpModule, Listener {

    public static final String ID = "welcome";
    static final String P = "smpcore.welcome.";

    static final List<Migration> MIGRATIONS = List.of(Migration.of(1,
            "CREATE TABLE welcome_kits (uuid TEXT PRIMARY KEY, given INTEGER NOT NULL)"));

    /** A starter kit entry such as {@code BREAD 16}. */
    record KitItem(String material, int amount) {

        static KitItem parse(String text, SettingsReader r) {
            String[] parts = text.trim().split("\\s+");
            int amount = 1;
            if (parts.length >= 2) {
                try {
                    amount = Math.max(1, Math.min(6400, Integer.parseInt(parts[1])));
                } catch (NumberFormatException e) {
                    r.problems().add("first-join.kit: '" + text + "' needs a number after the item");
                }
            }
            Material material = Material.matchMaterial(parts[0].toUpperCase(Locale.ROOT));
            if (material == null) {
                r.problems().add("first-join.kit: unknown item '" + parts[0] + "'");
                return null;
            }
            return new KitItem(material.name(), amount);
        }
    }

    record Settings(boolean joinMessages, boolean quitMessages, boolean firstJoinBroadcast, boolean kitEnabled, List<KitItem> kit,
                    String money, boolean motd, Duration motdDelay, boolean welcomeBack, Duration welcomeBackAfter) {

        static Settings read(SettingsReader r) {
            List<KitItem> kit = new ArrayList<>();
            for (String entry : r.strings("first-join.kit", List.of("BREAD 16", "STONE_SWORD 1", "STONE_PICKAXE 1", "TORCH 16"))) {
                KitItem item = KitItem.parse(entry, r);
                if (item != null) {
                    kit.add(item);
                }
            }
            return new Settings(
                    r.bool("join-messages", true),
                    r.bool("quit-messages", true),
                    r.bool("first-join.broadcast", true),
                    r.bool("first-join.kit-enabled", true),
                    List.copyOf(kit),
                    r.string("first-join.money", "0"),
                    r.bool("motd.enabled", true),
                    r.duration("motd.delay", Duration.ofSeconds(1), Duration.ZERO, Duration.ofMinutes(1)),
                    r.bool("welcome-back.enabled", true),
                    r.duration("welcome-back.after", Duration.ofDays(3), Duration.ofMinutes(1), Duration.ofDays(3650)));
        }
    }

    private final SMPCore core;
    private volatile Settings settings;

    public WelcomeModule(SMPCore core) {
        this.core = core;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public List<Migration> migrations() {
        return MIGRATIONS;
    }

    @Override
    public void declare(Declarations d) {
        d.command("motd", "mo").feature("motd").permission(P + "motd").handler(this::motd);

        d.feature("join-message").setting("join-messages");
        d.feature("quit-message").setting("quit-messages");
        d.feature("localized-messages").setting("join-messages");
        d.feature("first-join-broadcast").setting("first-join.broadcast");
        d.feature("first-join-number").setting("first-join.broadcast");
        d.feature("starter-kit").setting("first-join.kit");
        d.feature("starter-kit-once");
        d.feature("starter-money").setting("first-join.money").integration("module:economy");
        d.feature("motd").permission(P + "motd").command("motd").setting("motd");
        d.feature("welcome-back").setting("welcome-back");
        d.feature("silent").permission(P + "silent");

        d.permission(P + "motd", PermissionDefault.TRUE, "motd");
        d.permission(P + "silent", PermissionDefault.FALSE, "silent");
    }

    @Override
    public void enable(ModuleContext context) {
        settings = Settings.read(context.settings());
        context.listen(this);
    }

    @Override
    public void reload(ModuleContext context) {
        settings = Settings.read(context.settings());
    }

    private void broadcast(String key, TagResolver... resolvers) {
        for (Player online : Bukkit.getOnlinePlayers()) {
            core.messages().send(online, key, resolvers);
        }
        core.messages().send(Bukkit.getConsoleSender(), key, resolvers);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        Settings s = settings;
        PlayerDirectory.JoinInfo info = core.players().joinInfo(player.getUniqueId()).orElse(new PlayerDirectory.JoinInfo(false, 0));
        boolean silent = core.permissions().has(player, P + "silent");
        if (s.joinMessages()) {
            event.joinMessage(null);
            if (!silent) {
                if (info.firstJoin() && s.firstJoinBroadcast()) {
                    broadcast("welcome.first-join", Placeholder.unparsed("player", player.getName()),
                            Placeholder.unparsed("number", String.valueOf(core.players().count())));
                } else {
                    broadcast("welcome.join", Placeholder.unparsed("player", player.getName()));
                }
            }
        }
        if (info.firstJoin()) {
            giveStarter(player, s);
        } else if (s.welcomeBack() && info.previousLastSeen() > 0) {
            long away = System.currentTimeMillis() - info.previousLastSeen();
            if (away >= s.welcomeBackAfter().toMillis()) {
                core.messages().send(player, "welcome.back", Placeholder.unparsed("time", Durations.format(Duration.ofMillis(away))));
            }
        }
        if (s.motd()) {
            long ticks = Math.max(1, s.motdDelay().toMillis() / 50);
            Bukkit.getScheduler().runTaskLater(core.plugin(), () -> {
                if (player.isOnline() && core.permissions().has(player, P + "motd")) {
                    sendMotd(player);
                }
            }, ticks);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onQuit(PlayerQuitEvent event) {
        if (!settings.quitMessages()) {
            return;
        }
        event.quitMessage(null);
        Player player = event.getPlayer();
        if (!core.permissions().has(player, P + "silent")) {
            for (Player online : Bukkit.getOnlinePlayers()) {
                if (!online.equals(player)) {
                    core.messages().send(online, "welcome.quit", Placeholder.unparsed("player", player.getName()));
                }
            }
            core.messages().send(Bukkit.getConsoleSender(), "welcome.quit", Placeholder.unparsed("player", player.getName()));
        }
    }

    /** Records the kit first, so it is given at most once even if the player rejoins before anything else finishes. */
    private void giveStarter(Player player, Settings s) {
        if (!s.kitEnabled() && "0".equals(s.money())) {
            return;
        }
        claimOnce(player).thenAccept(first -> core.sync(() -> {
            if (!first || !player.isOnline()) {
                return;
            }
            if (s.kitEnabled() && !s.kit().isEmpty()) {
                List<ItemStack> items = new ArrayList<>();
                for (KitItem entry : s.kit()) {
                    Material material = Material.matchMaterial(entry.material());
                    if (material != null && material.isItem()) {
                        int left = entry.amount();
                        while (left > 0) {
                            int stack = Math.min(left, material.getMaxStackSize());
                            items.add(new ItemStack(material, stack));
                            left -= stack;
                        }
                    }
                }
                Map<Integer, ItemStack> leftover = player.getInventory().addItem(items.toArray(ItemStack[]::new));
                leftover.values().forEach(item -> player.getWorld().dropItem(player.getLocation(), item));
                core.messages().send(player, "welcome.kit");
            }
            giveMoney(player, s.money());
            core.audit().log(LogCategory.INVENTORY, "welcome", "starter kit", player.getName());
        }));
    }

    private CompletableFuture<Boolean> claimOnce(Player player) {
        return core.database().query(c -> {
            try (PreparedStatement statement = c.prepareStatement("INSERT OR IGNORE INTO welcome_kits(uuid, given) VALUES(?, ?)")) {
                statement.setString(1, player.getUniqueId().toString());
                statement.setLong(2, System.currentTimeMillis());
                return statement.executeUpdate() > 0;
            }
        });
    }

    private void giveMoney(Player player, String amount) {
        if (amount.isBlank() || "0".equals(amount.trim())) {
            return;
        }
        Economy economy = core.services().get(Economy.class).orElse(null);
        if (economy == null) {
            return;
        }
        Currency currency = economy.defaultCurrency();
        long minor = currency.parse(amount);
        if (minor <= 0) {
            core.logger().warning("welcome first-join.money '" + amount + "' is not an amount of " + currency.id());
            return;
        }
        economy.deposit(player.getUniqueId(), currency, minor, "welcome", "starter money").thenAccept(result -> core.sync(() -> {
            if (result.success() && player.isOnline()) {
                core.messages().send(player, "welcome.money", Placeholder.unparsed("amount", currency.format(minor)));
            }
        }));
    }

    private void motd(CommandCall call) throws CommandFailure {
        sendMotd(call.sender());
    }

    private void sendMotd(org.bukkit.command.CommandSender viewer) {
        String name = viewer.getName();
        core.messages().lines(viewer, "welcome.motd", Placeholder.unparsed("player", name),
                Placeholder.unparsed("online", String.valueOf(Bukkit.getOnlinePlayers().size())),
                Placeholder.unparsed("max", String.valueOf(Bukkit.getMaxPlayers()))).forEach(viewer::sendMessage);
    }
}
