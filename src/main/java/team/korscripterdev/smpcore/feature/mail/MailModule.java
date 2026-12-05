package team.korscripterdev.smpcore.feature.mail;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.permissions.PermissionDefault;
import team.korscripterdev.smpcore.audit.LogCategory;
import team.korscripterdev.smpcore.command.CommandCall;
import team.korscripterdev.smpcore.command.CommandFailure;
import team.korscripterdev.smpcore.command.SubcommandRouter;
import team.korscripterdev.smpcore.command.Suggester;
import team.korscripterdev.smpcore.configuration.SettingsReader;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.dialog.MainMenu;
import team.korscripterdev.smpcore.gui.Items;
import team.korscripterdev.smpcore.gui.PagedMenu;
import team.korscripterdev.smpcore.module.Declarations;
import team.korscripterdev.smpcore.module.ModuleContext;
import team.korscripterdev.smpcore.module.SmpModule;
import team.korscripterdev.smpcore.placeholder.AsyncValues;
import team.korscripterdev.smpcore.placeholder.PlaceholderRegistry;
import team.korscripterdev.smpcore.player.KnownPlayer;
import team.korscripterdev.smpcore.storage.Migration;
import team.korscripterdev.smpcore.util.Times;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Mail between players, including offline players, with items attached through a chest screen. Items are never
 * dropped by the mail system: what does not fit in the inventory stays in the mail, and a failed send gives the
 * items back.
 */
public final class MailModule implements SmpModule, Listener {

    public static final String ID = "mail";
    static final String P = "smpcore.mail.";

    record Settings(int maxInbox, int maxLength, boolean joinNotice) {
        static Settings read(SettingsReader r) {
            return new Settings(r.integer("max-inbox", 200, 1, 10_000), r.integer("max-length", 256, 16, 1024), r.bool("join-notice", true));
        }
    }

    /** The chest screen a player fills with items to send. */
    static final class Draft implements InventoryHolder {
        final UUID recipient;
        final String recipientName;
        final String message;
        final Inventory inventory;

        Draft(UUID recipient, String recipientName, String message, Component title) {
            this.recipient = recipient;
            this.recipientName = recipientName;
            this.message = message;
            this.inventory = Bukkit.createInventory(this, 27, title);
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private final SMPCore core;
    private final Set<Long> claiming = ConcurrentHashMap.newKeySet();
    private volatile MailStore store;
    private volatile Settings settings;

    public MailModule(SMPCore core) {
        this.core = core;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public List<Migration> migrations() {
        return MailStore.MIGRATIONS;
    }

    @Override
    public void declare(Declarations d) {
        Suggester known = call -> call.size() <= 1 ? List.copyOf(core.players().names()) : List.of();
        SubcommandRouter router = new SubcommandRouter()
                .route("send", List.of("s"), P + "send", "{player} {message}", this::send, known)
                .route("items", List.of("it"), P + "items", "{player} [{message}]", this::items, known)
                .route("read", List.of("r"), P + "use", "", call -> openInbox(call.player(), 0))
                .route("clear", List.of("cl"), P + "use", "", this::clear)
                .route("sendall", List.of("sa"), P + "sendall", "{message}", this::sendAll)
                .fallback(call -> openInbox(call.player(), 0));
        d.command("mail", "ml").feature("inbox").permission(P + "use").usage("[send|items|read|clear]").router(router);

        d.feature("inbox").permission(P + "use").command("mail").gui("chest:mail-inbox");
        d.feature("send").permission(P + "send").command("mail");
        d.feature("offline").command("mail");
        d.feature("items").permission(P + "items").command("mail").gui("chest:mail-draft");
        d.feature("items-returned").gui("chest:mail-draft");
        d.feature("claim").gui("chest:mail-inbox");
        d.feature("claim-partial").gui("chest:mail-inbox");
        d.feature("delete").gui("chest:mail-inbox");
        d.feature("clear").permission(P + "use").command("mail");
        d.feature("sendall").permission(P + "sendall").command("mail");
        d.feature("join-notice").setting("join-notice");
        d.feature("inbox-limit").setting("max-inbox");
        d.feature("length-limit").setting("max-length");
        d.feature("menu-entry").gui("dialog:menu");

        d.permission(P + "use", PermissionDefault.TRUE, "inbox");
        d.permission(P + "send", PermissionDefault.TRUE, "send");
        d.permission(P + "items", PermissionDefault.TRUE, "items");
        d.permission(P + "sendall", PermissionDefault.OP, "sendall");
        d.feature("placeholder-unread").integration("PlaceholderAPI");
        d.feature("placeholder-total").integration("PlaceholderAPI");
        d.feature("placeholder-items").integration("PlaceholderAPI");
    }

    @Override
    public void enable(ModuleContext context) {
        registerPlaceholders(context);
        settings = Settings.read(context.settings());
        store = new MailStore(core.database());
        context.listen(this);
        core.mainMenu().add(new MainMenu.Entry("mail", MainMenu.Section.PLAYER, 65, ID + ".menu-entry", P + "use",
                p -> core.messages().render(p, "mail.menu"), p -> Component.empty(), p -> openInbox(p, 0)));
        context.onClose(() -> {
            core.mainMenu().remove("mail");
            // Close open drafts so their items are sent or returned before the module goes away.
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (player.getOpenInventory().getTopInventory().getHolder(false) instanceof Draft) {
                    player.closeInventory();
                }
            }
        });
    }

    @Override
    public void reload(ModuleContext context) {
        settings = Settings.read(context.settings());
    }

    // sending

    private String message(CommandCall call, int from) throws CommandFailure {
        String text = call.joinFrom(from).trim();
        if (text.length() > settings.maxLength()) {
            throw new CommandFailure("mail.too-long", Placeholder.unparsed("limit", String.valueOf(settings.maxLength())));
        }
        return text;
    }

    private void send(CommandCall call) throws CommandFailure {
        call.requireSize(2);
        KnownPlayer target = call.known(0);
        String text = message(call, 1);
        UUID sender = call.sender() instanceof Player p ? p.getUniqueId() : null;
        store.counts(target.uuid()).thenAccept(counts -> {
            if (counts[0] >= settings.maxInbox()) {
                core.sync(() -> call.reply("mail.inbox-full", Placeholder.unparsed("player", target.name())));
                return;
            }
            store.send(sender, call.sender().getName(), target.uuid(), text, null, 0).thenAccept(id -> core.sync(() -> {
                call.reply("mail.sent", Placeholder.unparsed("player", target.name()));
                notifyRecipient(target.uuid(), call.sender().getName());
            }));
        });
    }

    private void items(CommandCall call) throws CommandFailure {
        Player player = call.player();
        KnownPlayer target = call.known(0);
        if (target.uuid().equals(player.getUniqueId())) {
            throw new CommandFailure("player.self");
        }
        String text = call.size() >= 2 ? message(call, 1) : "";
        store.counts(target.uuid()).thenAccept(counts -> core.sync(() -> {
            if (counts[0] >= settings.maxInbox()) {
                call.reply("mail.inbox-full", Placeholder.unparsed("player", target.name()));
                return;
            }
            Draft draft = new Draft(target.uuid(), target.name(), text,
                    core.messages().render(player, "mail.draft-title", Placeholder.unparsed("player", target.name())));
            player.openInventory(draft.getInventory());
            call.reply("mail.draft-help");
        }));
    }

    @EventHandler
    public void onDraftClose(InventoryCloseEvent event) {
        if (!(event.getInventory().getHolder(false) instanceof Draft draft) || !(event.getPlayer() instanceof Player player)) {
            return;
        }
        List<ItemStack> items = Arrays.stream(draft.inventory.getContents()).filter(Objects::nonNull).filter(i -> !i.getType().isAir())
                .map(ItemStack::clone).toList();
        draft.inventory.clear();
        if (items.isEmpty()) {
            core.messages().send(player, "mail.draft-empty");
            return;
        }
        byte[] bytes = ItemStack.serializeItemsAsBytes(items);
        int count = items.stream().mapToInt(ItemStack::getAmount).sum();
        store.send(player.getUniqueId(), player.getName(), draft.recipient, draft.message, bytes, items.size()).whenComplete((id, error) -> core.sync(() -> {
            if (error != null || id == null || id < 0) {
                core.logger().warning("Could not store mail items from " + player.getName() + ", giving them back: " + error);
                giveBack(player, items);
                core.messages().send(player, "mail.send-failed");
                return;
            }
            core.audit().log(LogCategory.INVENTORY, player.getName(), "mail " + count + " items", draft.recipientName);
            core.messages().send(player, "mail.sent-items", Placeholder.unparsed("player", draft.recipientName),
                    Placeholder.unparsed("count", String.valueOf(count)));
            notifyRecipient(draft.recipient, player.getName());
        }));
    }

    /** Puts items back into the inventory; anything that does not fit lands at the player's feet. */
    private void giveBack(Player player, List<ItemStack> items) {
        Map<Integer, ItemStack> leftover = player.getInventory().addItem(items.toArray(ItemStack[]::new));
        Location at = player.getLocation();
        leftover.values().forEach(item -> player.getWorld().dropItem(at, item));
    }

    private void sendAll(CommandCall call) throws CommandFailure {
        call.requireSize(1);
        String text = message(call, 0);
        UUID sender = call.sender() instanceof Player p ? p.getUniqueId() : null;
        List<UUID> recipients = core.players().names().stream().map(name -> core.players().byName(name))
                .flatMap(java.util.Optional::stream).map(KnownPlayer::uuid).filter(uuid -> !uuid.equals(sender)).toList();
        for (UUID recipient : recipients) {
            store.send(sender, call.sender().getName(), recipient, text, null, 0);
        }
        core.audit().log(LogCategory.ADMINISTRATION, call.sender().getName(), "mail everyone", text);
        call.reply("mail.sent-all", Placeholder.unparsed("count", String.valueOf(recipients.size())));
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (!online.getUniqueId().equals(sender)) {
                core.messages().send(online, "mail.received", Placeholder.unparsed("player", call.sender().getName()));
            }
        }
    }

    private void notifyRecipient(UUID recipient, String senderName) {
        Player online = Bukkit.getPlayer(recipient);
        if (online != null) {
            core.messages().send(online, "mail.received", Placeholder.unparsed("player", senderName));
        }
    }

    // reading

    void openInbox(Player player, int page) {
        store.inbox(player.getUniqueId()).thenAccept(mails -> core.sync(() -> new PagedMenu<>(core.messages(), "mail.inbox-title", mails, 6,
                (viewer, mail) -> {
                    List<Component> lore = new ArrayList<>();
                    if (mail.message() != null && !mail.message().isEmpty()) {
                        for (String line : wrap(mail.message(), 40)) {
                            lore.add(Component.text(line).color(net.kyori.adventure.text.format.NamedTextColor.WHITE)
                                    .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
                        }
                    }
                    lore.addAll(core.messages().lines(viewer, mail.hasItems() ? "mail.item-lore-items" : "mail.item-lore",
                            Placeholder.unparsed("date", Times.date(mail.created())),
                            Placeholder.unparsed("count", String.valueOf(mail.itemCount()))));
                    Material icon = mail.hasItems() ? Material.CHEST : mail.read() ? Material.PAPER : Material.WRITABLE_BOOK;
                    return new PagedMenu.Entry(Items.icon(icon, core.messages().render(viewer, mail.read() ? "mail.item-read" : "mail.item-unread",
                            Placeholder.unparsed("player", mail.senderName())), lore), (clicker, click) -> {
                        if (click.isRightClick()) {
                            delete(clicker, mail);
                        } else if (mail.hasItems()) {
                            claim(clicker, mail);
                        } else if (!mail.read()) {
                            store.markRead(mail.id()).thenRun(() -> core.sync(() -> openInbox(clicker, page)));
                        }
                    });
                }).open(player, page)));
    }

    static List<String> wrap(String text, int width) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            if (line.length() > 0 && line.length() + 1 + word.length() > width) {
                lines.add(line.toString());
                line.setLength(0);
            }
            while (word.length() > width) {
                if (line.length() > 0) {
                    lines.add(line.toString());
                    line.setLength(0);
                }
                lines.add(word.substring(0, width));
                word = word.substring(width);
            }
            if (line.length() > 0) {
                line.append(' ');
            }
            line.append(word);
        }
        if (line.length() > 0) {
            lines.add(line.toString());
        }
        return lines;
    }

    private void claim(Player player, MailStore.Mail mail) {
        if (!claiming.add(mail.id())) {
            return;
        }
        ItemStack[] stored = ItemStack.deserializeItemsFromBytes(mail.items());
        ItemStack[] items = Arrays.stream(stored).filter(Objects::nonNull).filter(i -> !i.getType().isAir()).toArray(ItemStack[]::new);
        List<ItemStack> left = new ArrayList<>(player.getInventory().addItem(items).values());
        byte[] rest = left.isEmpty() ? null : ItemStack.serializeItemsAsBytes(left);
        int claimed = Arrays.stream(items).mapToInt(ItemStack::getAmount).sum() - left.stream().mapToInt(ItemStack::getAmount).sum();
        store.setItems(mail.id(), rest, left.size()).whenComplete((ignored, error) -> core.sync(() -> {
            claiming.remove(mail.id());
            if (error != null) {
                core.logger().severe("Could not update mail " + mail.id() + " after " + player.getName() + " claimed items: " + error);
            }
            core.audit().log(LogCategory.INVENTORY, player.getName(), "claim " + claimed + " mail items", mail.senderName());
            core.messages().send(player, left.isEmpty() ? "mail.claimed" : "mail.claimed-partly",
                    Placeholder.unparsed("count", String.valueOf(claimed)));
            openInbox(player, 0);
        }));
    }

    private void delete(Player player, MailStore.Mail mail) {
        if (mail.hasItems()) {
            core.messages().send(player, "mail.delete-has-items");
            return;
        }
        store.delete(mail.id()).thenAccept(deleted -> core.sync(() -> openInbox(player, 0)));
    }

    private void clear(CommandCall call) throws CommandFailure {
        Player player = call.player();
        if (!core.interactions().confirmed(call, ID, "mail.confirm-clear")) {
            return;
        }
        store.clearRead(player.getUniqueId()).thenAccept(count -> core.sync(() ->
                call.reply("mail.cleared", Placeholder.unparsed("count", String.valueOf(count)))));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!settings.joinNotice()) {
            return;
        }
        Player player = event.getPlayer();
        store.counts(player.getUniqueId()).thenAccept(counts -> core.sync(() -> {
            if (player.isOnline() && (counts[1] > 0 || counts[2] > 0)) {
                core.messages().send(player, "mail.join-notice", Placeholder.unparsed("unread", String.valueOf(counts[1])),
                        Placeholder.unparsed("items", String.valueOf(counts[2])));
            }
        }));
    }

    private void registerPlaceholders(ModuleContext context) {
        PlaceholderRegistry r = core.placeholders();
        AsyncValues<UUID, int[]> counts = new AsyncValues<>(uuid -> store.counts(uuid), r::refreshMillis);
        String[][] names = {{"mail_total", "placeholder-total"}, {"mail_unread", "placeholder-unread"}, {"mail_items", "placeholder-items"}};
        for (int i = 0; i < names.length; i++) {
            int column = i;
            context.onClose(r.register(ID, names[i][0], names[i][1], (p, a) -> {
                int[] c = counts.get(p.getUniqueId());
                return c == null ? r.loading(p) : String.valueOf(c[column]);
            }));
        }
    }
}
