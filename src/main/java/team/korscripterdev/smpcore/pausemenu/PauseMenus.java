package team.korscripterdev.smpcore.pausemenu;

import com.destroystokyo.paper.ClientOption;
import io.netty.channel.Channel;
import io.papermc.paper.connection.PlayerCommonConnection;
import io.papermc.paper.connection.PlayerConfigurationConnection;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.event.connection.configuration.PlayerConnectionInitialConfigureEvent;
import io.papermc.paper.event.connection.configuration.PlayerConnectionReconfigureEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandSendEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerLocaleChangeEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import team.korscripterdev.smpcore.bootstrap.EscMenu;
import team.korscripterdev.smpcore.bootstrap.SMPCoreBootstrap;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.dialog.MainMenu;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.logging.Level;

/**
 * Gives every player the pause-screen menu in their own language, with the entries their permissions allow.
 *
 * <p>While a player connects (configuration phase), their menu is built once per available language and the
 * dialog registry sent to them carries one language per slot ({@link EscMenu}); the pause-screen tag points at the
 * slot of their language. When their language changes later, only the dialog tags are sent again, pointing at
 * another slot the client already has. The client reads that tag each time the pause screen opens, so the next
 * ESC shows the new language, without reconnecting.
 *
 * <p>Permissions cannot be asked before the player has joined, so the entries follow
 * {@link team.korscripterdev.smpcore.permission.PermissionService#predict}. The guess is checked after joining
 * and stored for the next connection; a click is always checked again by {@link MainMenu#openEntry}.
 */
public final class PauseMenus implements Listener {

    /** One connecting or connected player's menus, and what their client was told. */
    private static final class Session {
        final UUID player;
        final Map<String, Object> menus;
        final Set<String> shown;
        volatile PlayerCommonConnection connection;
        /** Language of each slot, fixed when the registry is sent. */
        volatile List<String> slotLanguages = List.of();
        /** Network id of each slot in this client's dialog registry. */
        volatile int[] slotIds = new int[0];
        /** Network id the pause-screen tag points at now, -1 before the tags were sent. */
        volatile int target = -1;
        /** Set once the player is in the world and their permissions can be asked. */
        volatile boolean joined;
        /** The entries the player was last told to reconnect for, so the notice is not repeated. */
        volatile Set<String> noticeFor = Set.of();

        Session(UUID player, Map<String, Object> menus, Set<String> shown, PlayerCommonConnection connection) {
            this.player = player;
            this.menus = menus;
            this.shown = shown;
            this.connection = connection;
        }
    }

    /** Stored next to the permission results: whether the player was an operator then. */
    private static final String OPERATOR = "@operator";

    private final SMPCore core;
    private final PauseMenuProtocol protocol;
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();
    private volatile boolean failureReported;

    private PauseMenus(SMPCore core, PauseMenuProtocol protocol) {
        this.core = core;
        this.protocol = protocol;
    }

    /**
     * Starts per-player menus, or explains in the log why the pause screen keeps the server language.
     *
     * @return null when this server cannot do it, or when the pause-screen menu is off
     */
    public static PauseMenus start(SMPCore core) {
        if (!core.config().yaml().getBoolean("esc-menu.enabled", true)) {
            return null;
        }
        PauseMenuProtocol protocol;
        try {
            protocol = PauseMenuProtocol.load();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            core.logger().warning("The pause screen menu stays in the server language for everyone: this server "
                    + "version does not offer what per-player menus need (" + e + ")");
            return null;
        }
        PauseMenus menus = new PauseMenus(core, protocol);
        Bukkit.getPluginManager().registerEvents(menus, core.plugin());
        core.messages().onLocaleChange(uuid -> core.sync(() -> {
            if (uuid == null) {
                Bukkit.getOnlinePlayers().forEach(menus::refresh);
            } else {
                Player player = Bukkit.getPlayer(uuid);
                if (player != null) {
                    menus.refresh(player);
                }
            }
        }));
        return menus;
    }

    /** Takes the handlers out of the connections, for when the plugin stops. */
    public void stop() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            try {
                PauseMenuProtocol.uninstall(protocol.channel(player.getConnection()));
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // the connection is closing anyway
            }
        }
        sessions.clear();
    }

    @EventHandler
    public void onInitialConfigure(PlayerConnectionInitialConfigureEvent event) {
        prepare(event.getConnection());
    }

    @EventHandler
    public void onReconfigure(PlayerConnectionReconfigureEvent event) {
        prepare(event.getConnection());
    }

    /** Runs before the registries are sent: builds the menus and puts the handler into the connection. */
    private void prepare(PlayerConfigurationConnection connection) {
        UUID uuid = connection.getProfile().getId();
        if (uuid == null) {
            return;
        }
        try {
            Map<String, Boolean> seen = lastSeen(uuid);
            Map<String, Boolean> guessed = new HashMap<>();
            Predicate<String> allowed = node -> guessed.computeIfAbsent(node,
                    n -> core.permissions().predict(uuid, n, seen));
            List<EscMenu.Item> items = items(allowed);
            Map<String, Object> menus = new HashMap<>();
            for (String language : core.messages().availableLocales()) {
                menus.put(language, protocol.encode(menu(language, items)));
            }
            Set<String> shown = new HashSet<>();
            items.forEach(item -> shown.add(item.id()));
            sessions.put(uuid, new Session(uuid, Map.copyOf(menus), Set.copyOf(shown), connection));
            Channel channel = protocol.channel(connection);
            if (!PauseMenuProtocol.install(channel, new PauseMenuHandler(this, uuid))) {
                sessions.remove(uuid);
                report(new IllegalStateException("unexpected network pipeline " + channel.pipeline().names()));
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            sessions.remove(uuid);
            report(e);
        }
    }

    /**
     * The stored permission results, unless the player was made or unmade an operator since; then the permission
     * defaults are the better guess.
     */
    private Map<String, Boolean> lastSeen(UUID uuid) {
        Map<String, Boolean> seen = core.players().menuPermissions(uuid);
        Boolean wasOperator = seen.get(OPERATOR);
        if (wasOperator != null && wasOperator != Bukkit.getOfflinePlayer(uuid).isOp()) {
            return Map.of();
        }
        return seen;
    }

    /** The entries to show, in menu order, plus Administration when the player may open any of it. */
    private List<EscMenu.Item> items(Predicate<String> allowed) {
        MainMenu menu = core.mainMenu();
        Set<String> personal = new HashSet<>();
        menu.visible(MainMenu.Section.PLAYER, allowed).forEach(entry -> personal.add(entry.id()));
        List<EscMenu.Item> items = new ArrayList<>();
        for (EscMenu.Item item : EscMenu.ITEMS) {
            if (personal.contains(item.id())) {
                items.add(item);
            }
        }
        if (core.config().yaml().getBoolean("esc-menu.admin-button", true)
                && !menu.visible(MainMenu.Section.ADMIN, allowed).isEmpty()) {
            items.add(EscMenu.ADMIN);
        }
        return items;
    }

    /** The pause-screen dialog for one language, as config.yml's esc-menu section describes it. */
    private Dialog menu(String language, List<EscMenu.Item> items) {
        YamlConfiguration config = core.config().yaml();
        Component title = core.messages().deserialize(SMPCoreBootstrap.title(config.getString("esc-menu.title", ""),
                text(language, "menu.server-menu")));
        DialogType type;
        List<DialogBody> body = List.of();
        if ("button".equalsIgnoreCase(config.getString("esc-menu.style", "menu"))) {
            String label = SMPCoreBootstrap.buttonText(config.getString("esc-menu.button", ""), text(language, "menu.open-full"));
            type = DialogType.notice(ActionButton.builder(core.messages().deserialize(label)).width(200)
                    .action(DialogAction.customClick(SMPCoreBootstrap.OPEN_MENU, null)).build());
        } else if (items.isEmpty()) {
            // a multi-action dialog needs at least one button
            type = DialogType.notice();
            body = List.of(DialogBody.plainMessage(core.messages().render(language, "menu.nothing")));
        } else {
            List<ActionButton> buttons = new ArrayList<>();
            for (EscMenu.Item item : items) {
                ActionButton.Builder button = ActionButton.builder(core.messages().render(language, item.labelKey()))
                        .width(150).action(DialogAction.customClick(EscMenu.clickKey(item), null));
                if (item == EscMenu.ADMIN) {
                    button.tooltip(core.messages().render(language, "menu.admin-tooltip"));
                }
                buttons.add(button.build());
            }
            type = DialogType.multiAction(buttons).columns(2).build();
        }
        DialogType finalType = type;
        List<DialogBody> finalBody = body;
        return Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(title).body(finalBody).canCloseWithEscape(true).pause(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE).build())
                .type(finalType));
    }

    private String text(String language, String key) {
        String value = core.messages().raw(language, key);
        return value == null ? key : value;
    }

    /**
     * Called from the network thread for every packet the player is sent. Fills the slots of the dialog registry
     * with this player's menus, and points the dialog tags at the slot of their language.
     */
    Object rewrite(UUID uuid, Object message) {
        Session session = sessions.get(uuid);
        if (session == null) {
            return message;
        }
        try {
            List<Object> entries = protocol.dialogEntries(message);
            if (entries != null) {
                return fillSlots(session, message, entries);
            }
            Map<Object, int[]> tags = protocol.dialogTags(message);
            if (tags != null) {
                return pointTags(session, message, tags);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            report(e);
        }
        return message;
    }

    private Object fillSlots(Session session, Object message, List<Object> entries) throws ReflectiveOperationException {
        List<Integer> positions = new ArrayList<>();
        for (int position = 0; position < entries.size(); position++) {
            String[] key = protocol.key(entries.get(position));
            int slot = EscMenu.slotIndex(key[0], key[1]);
            if (slot >= 0) {
                while (positions.size() <= slot) {
                    positions.add(-1);
                }
                positions.set(slot, position);
            }
        }
        if (positions.isEmpty() || positions.contains(-1)) {
            return message; // the slots were not registered as expected; leave the registry alone
        }
        String language = core.messages().localeOf(session.player, clientLanguage(session));
        List<String> languages = EscMenu.assignSlots(core.messages().availableLocales(), positions.size(), language);
        List<Object> rewritten = PauseMenuProtocol.copy(entries);
        for (int slot = 0; slot < languages.size(); slot++) {
            Object menu = session.menus.get(languages.get(slot));
            if (menu != null) {
                rewritten.set(positions.get(slot), protocol.withData(entries.get(positions.get(slot)), menu));
            }
        }
        session.slotLanguages = languages;
        session.slotIds = positions.stream().mapToInt(Integer::intValue).toArray();
        return protocol.dialogRegistryPacket(rewritten);
    }

    private Object pointTags(Session session, Object message, Map<Object, int[]> tags)
            throws ReflectiveOperationException {
        int[] slotIds = session.slotIds;
        if (slotIds.length == 0) {
            return message;
        }
        int target = targetId(session);
        Set<Integer> slots = new HashSet<>();
        for (int id : slotIds) {
            slots.add(id);
        }
        boolean changed = false;
        Map<Object, int[]> pointed = new java.util.LinkedHashMap<>();
        for (Map.Entry<Object, int[]> tag : tags.entrySet()) {
            int[] retargeted = EscMenu.retarget(tag.getValue(), slots, target);
            pointed.put(tag.getKey(), retargeted == null ? tag.getValue() : retargeted);
            changed |= retargeted != null;
        }
        session.target = target;
        return changed ? protocol.withDialogTags(message, pointed) : message;
    }

    /** Network id of the slot in the player's language, else the server language's, else the first slot. */
    private int targetId(Session session) {
        List<String> languages = session.slotLanguages;
        int slot = languages.indexOf(core.messages().localeOf(session.player, clientLanguage(session)));
        if (slot < 0) {
            slot = languages.indexOf(core.messages().serverLocale());
        }
        return session.slotIds[Math.max(slot, 0)];
    }

    private static String clientLanguage(Session session) {
        try {
            return session.connection.getClientOption(ClientOption.LOCALE);
        } catch (RuntimeException e) {
            return "";
        }
    }

    /**
     * Points the player's pause-screen tag at the slot of their current language, when it points elsewhere. The
     * server's dialog tags are sent and the handler rewrites them on the way out.
     */
    public void refresh(Player player) {
        Session session = sessions.get(player.getUniqueId());
        if (session == null || session.slotIds.length == 0 || !player.isOnline()) {
            return;
        }
        if (targetId(session) == session.target) {
            return;
        }
        try {
            protocol.send(player.getConnection(), protocol.dialogTagsPacket());
        } catch (ReflectiveOperationException | RuntimeException e) {
            report(e);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        Session session = sessions.get(player.getUniqueId());
        if (session != null) {
            session.connection = player.getConnection();
        }
        // permissions plugins finish setting up the player during join, so look one tick later
        Bukkit.getScheduler().runTask(core.plugin(), () -> {
            if (player.isOnline()) {
                Session joined = sessions.get(player.getUniqueId());
                if (joined != null) {
                    joined.joined = true;
                }
                observe(player, true);
                refresh(player);
            }
        });
    }

    /** Sent whenever the server resends the command list, which permission changes do. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onCommandsSent(PlayerCommandSendEvent event) {
        Player player = event.getPlayer();
        core.sync(() -> {
            if (player.isOnline()) {
                observe(player, true);
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onLocaleChange(PlayerLocaleChangeEvent event) {
        Player player = event.getPlayer();
        // the new client language is stored after this event
        Bukkit.getScheduler().runTask(core.plugin(), () -> refresh(player));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        observe(event.getPlayer(), false);
        sessions.remove(event.getPlayer().getUniqueId());
    }

    /**
     * Stores the player's real permissions for the menu entries, which the next connection starts from. When the
     * entries they allow differ from the ones this connection's pause screen shows, the player is told to
     * reconnect: the client cannot be sent new registry entries during play. This runs after joining and whenever
     * the server resends the command list, which permission changes, module and feature switches, super
     * administrator changes and reloads all do.
     *
     * @param notify whether to tell the player, false when they are leaving
     */
    private void observe(Player player, boolean notify) {
        Map<String, Boolean> results = new HashMap<>();
        for (MainMenu.Section section : MainMenu.Section.values()) {
            for (MainMenu.Entry entry : core.mainMenu().visible(section, node -> true)) {
                String node = entry.permission();
                if (node != null && !node.isEmpty()) {
                    results.computeIfAbsent(node, n -> core.permissions().has(player, n));
                }
            }
        }
        results.put(OPERATOR, player.isOp());
        core.players().setMenuPermissions(player.getUniqueId(), results);
        Session session = sessions.get(player.getUniqueId());
        if (!notify || session == null || !session.joined) {
            return;
        }
        Set<String> actual = new HashSet<>();
        items(node -> core.permissions().has(player, node)).forEach(item -> actual.add(item.id()));
        if (staleNotice(session.shown, actual, session.noticeFor)) {
            session.noticeFor = Set.copyOf(actual);
            core.messages().send(player, "menu.esc-reconnect");
        }
    }

    /**
     * Whether to tell a player to reconnect: the entries they may use differ from the ones their pause screen
     * shows, and they have not been told about these entries already.
     */
    static boolean staleNotice(Set<String> shown, Set<String> actual, Set<String> alreadyToldFor) {
        return !actual.equals(shown) && !actual.equals(alreadyToldFor);
    }

    /** Which entries a player's pause screen shows, for the status command and tests. */
    public Set<String> shown(UUID player) {
        Session session = sessions.get(player);
        return session == null ? Set.of() : session.shown;
    }

    private void report(Exception e) {
        if (!failureReported) {
            failureReported = true;
            core.logger().log(Level.WARNING, "Could not give a player their own pause screen menu; "
                    + "they see the server-language menu instead", e);
        }
    }
}
