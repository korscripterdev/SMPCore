package team.korscripterdev.smpcore.feature.placeholders;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.permissions.PermissionDefault;
import team.korscripterdev.smpcore.command.CommandCall;
import team.korscripterdev.smpcore.command.CommandFailure;
import team.korscripterdev.smpcore.command.SubcommandRouter;
import team.korscripterdev.smpcore.configuration.SettingsReader;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.integration.IntegrationPolicy;
import team.korscripterdev.smpcore.interactive.PageView;
import team.korscripterdev.smpcore.module.Declarations;
import team.korscripterdev.smpcore.module.ModuleContext;
import team.korscripterdev.smpcore.module.SmpModule;
import team.korscripterdev.smpcore.placeholder.PlaceholderRegistry;
import team.korscripterdev.smpcore.player.KnownPlayer;
import team.korscripterdev.smpcore.registry.FeatureDefinition;

import java.time.Duration;
import java.util.List;
import java.util.Locale;

/**
 * Offers the placeholders that modules register, as {@code %smpcore_<name>%}, to PlaceholderAPI, and lets staff
 * list and try them with {@code /placeholders}.
 */
public final class PlaceholdersModule implements SmpModule {

    public static final String ID = "placeholders";
    private static final String P = "smpcore.placeholders.";
    private static final int PAGE_SIZE = 10;

    record Settings(IntegrationPolicy papiPolicy, Duration refresh) {
        static Settings read(SettingsReader r) {
            String raw = r.string("placeholderapi.policy", "AUTO");
            IntegrationPolicy policy = IntegrationPolicy.parse(raw).orElseGet(() -> {
                r.problems().add("placeholderapi.policy '" + raw + "' is not one of AUTO, DISABLED");
                return IntegrationPolicy.AUTO;
            });
            return new Settings(policy, r.duration("refresh", Duration.ofSeconds(5), Duration.ofMillis(250), Duration.ofMinutes(10)));
        }

        /** Only DISABLED keeps SMPCore away from PlaceholderAPI; there is nothing to choose between otherwise. */
        boolean usePlaceholderApi() {
            return papiPolicy != IntegrationPolicy.DISABLED;
        }
    }

    private final SMPCore core;
    private volatile Settings settings;
    private Runnable papiDisconnect;

    public PlaceholdersModule(SMPCore core) {
        this.core = core;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public void declare(Declarations d) {
        SubcommandRouter router = new SubcommandRouter()
                .route("list", List.of("l"), P + "list", "[{query}] [{page}]", this::list)
                .route("parse", List.of("p"), P + "parse", "{player} {text}", this::parse)
                .route("status", List.of("s"), P + "status", "", this::status)
                .fallback(this::list);
        d.command("placeholders", "phs").feature("list").permission(P + "list")
                .usage("[list|parse|status]").router(router);

        d.feature("registry").unitTested();
        d.feature("arguments").unitTested();
        d.feature("cache").setting("refresh").unitTested();
        d.feature("placeholderapi").integration("PlaceholderAPI").setting("placeholderapi.policy");
        d.feature("placeholderapi-late-start").integration("PlaceholderAPI");
        d.feature("translated-words");
        d.feature("list").permission(P + "list").command("placeholders");
        d.feature("parse").permission(P + "parse").command("placeholders");
        d.feature("parse-other-plugins").permission(P + "parse").command("placeholders").integration("PlaceholderAPI");
        d.feature("status").permission(P + "status").command("placeholders");
        d.feature("player-language");
        d.feature("modules-enabled");
        d.feature("features-active");

        d.permission(P + "list", PermissionDefault.OP, "list");
        d.permission(P + "parse", PermissionDefault.OP, "parse");
        d.permission(P + "status", PermissionDefault.OP, "status");
    }

    @Override
    public void enable(ModuleContext context) {
        settings = Settings.read(context.settings());
        PlaceholderRegistry registry = core.placeholders();
        registry.refreshMillis(settings.refresh().toMillis());
        context.onClose(registry.register(ID, "player_language", "player-language",
                (player, arg) -> player instanceof Player online ? core.messages().localeOf(online)
                        : core.messages().localeOf(player.getUniqueId(), null)));
        context.onClose(registry.register(new PlaceholderRegistry.Entry("modules_enabled", ID, ID + ".modules-enabled", "",
                false, (player, arg) -> String.valueOf(core.modules().modules().stream()
                .filter(m -> core.modules().isEnabled(m.id())).count()))));
        context.onClose(registry.register(new PlaceholderRegistry.Entry("features_active", ID, ID + ".features-active", "",
                false, (player, arg) -> String.valueOf(core.features().all().stream()
                .filter(f -> core.features().isActive(f.id())).count()))));

        connect();
        context.listen(new Listener() {
            // PlaceholderAPI started or stopped after SMPCore, for example by a plugin manager
            @EventHandler
            public void onEnable(PluginEnableEvent event) {
                if (event.getPlugin().getName().equals("PlaceholderAPI")) {
                    connect();
                }
            }

            @EventHandler
            public void onDisable(PluginDisableEvent event) {
                if (event.getPlugin().getName().equals("PlaceholderAPI")) {
                    disconnect();
                }
            }
        });
        context.onClose(this::disconnect);
    }

    @Override
    public void reload(ModuleContext context) {
        Settings updated = Settings.read(context.settings());
        boolean changed = updated.usePlaceholderApi() != settings.usePlaceholderApi();
        settings = updated;
        core.placeholders().refreshMillis(updated.refresh().toMillis());
        if (changed) {
            connect();
        }
    }

    private static boolean papiRunning() {
        return Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI");
    }

    private synchronized void connect() {
        disconnect();
        if (!settings.usePlaceholderApi() || !papiRunning()) {
            return;
        }
        try {
            papiDisconnect = PlaceholderApiHook.register(core.plugin(), core.placeholders());
            if (papiDisconnect == null) {
                core.logger().warning("PlaceholderAPI refused the smpcore placeholders");
            }
        } catch (LinkageError | RuntimeException e) {
            core.logger().warning("Could not offer placeholders to PlaceholderAPI: " + e);
        }
    }

    private synchronized void disconnect() {
        if (papiDisconnect != null) {
            try {
                papiDisconnect.run();
            } catch (LinkageError | RuntimeException ignored) {
                // PlaceholderAPI is already gone
            }
            papiDisconnect = null;
        }
    }

    private synchronized boolean connected() {
        return papiDisconnect != null;
    }

    private void list(CommandCall call) {
        String query = call.size() >= 1 && !call.arg(0).matches("\\d{1,4}") ? call.arg(0).toLowerCase(Locale.ROOT) : null;
        int page = call.size() >= 1 && call.last().matches("\\d{1,4}") ? Integer.parseInt(call.last()) : 1;
        OfflinePlayer viewer = call.sender() instanceof Player player ? player : null;
        List<PlaceholderRegistry.Entry> entries = core.placeholders().all().stream()
                .filter(e -> core.features().isActive(e.feature()))
                .filter(e -> query == null || e.name().contains(query) || e.module().equals(query))
                .toList();
        if (entries.isEmpty()) {
            call.reply("placeholders.none");
            return;
        }
        PageView view = PageView.of(entries.size(), PAGE_SIZE, page);
        call.reply("placeholders.header", Placeholder.unparsed("page", String.valueOf(view.page())),
                Placeholder.unparsed("pages", String.valueOf(view.pages())));
        for (PlaceholderRegistry.Entry entry : view.slice(entries)) {
            String name = "%" + PlaceholderRegistry.PREFIX + entry.name()
                    + (entry.argument().isEmpty() ? "" : "[_" + entry.argument() + "]") + "%";
            String value = entry.needsPlayer() && viewer == null ? null : core.placeholders().resolve(viewer, entry.name());
            FeatureDefinition feature = core.features().get(entry.feature());
            call.reply(value == null || value.isEmpty() ? "placeholders.entry-no-value" : "placeholders.entry",
                    Placeholder.unparsed("name", name), Placeholder.unparsed("value", value == null ? "" : value),
                    Placeholder.component("description", feature == null ? net.kyori.adventure.text.Component.empty()
                            : core.messages().render(call.sender(), feature.translationKey())));
        }
        core.interactions().sendPageBar(call.sender(), ID, view, "placeholders",
                p -> query == null ? new String[]{"list", String.valueOf(p)} : new String[]{"list", query, String.valueOf(p)}, query);
    }

    private void parse(CommandCall call) throws CommandFailure {
        call.requireSize(2);
        KnownPlayer known = call.known(0);
        OfflinePlayer target = Bukkit.getOfflinePlayer(known.uuid());
        String text = call.joinFrom(1);
        String result = core.placeholders().apply(target, text);
        if (connected()) {
            try {
                result = PlaceholderApiHook.apply(target, result);
            } catch (LinkageError | RuntimeException e) {
                core.logger().warning("PlaceholderAPI could not fill in placeholders: " + e);
            }
        }
        call.reply("placeholders.parsed", Placeholder.unparsed("player", known.name()), Placeholder.unparsed("text", text),
                Placeholder.unparsed("result", result));
    }

    private void status(CommandCall call) {
        call.reply("placeholders.status", Placeholder.unparsed("count", String.valueOf(core.placeholders().all().size())),
                Placeholder.unparsed("refresh", String.valueOf(settings.refresh().toMillis() / 1000.0)));
        if (!papiRunning()) {
            call.reply("placeholders.papi-missing");
        } else if (!settings.usePlaceholderApi()) {
            call.reply("placeholders.papi-disabled");
        } else {
            call.reply(connected() ? "placeholders.papi-connected" : "placeholders.papi-refused");
        }
    }
}
