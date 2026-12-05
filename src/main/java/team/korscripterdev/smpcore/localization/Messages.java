package team.korscripterdev.smpcore.localization;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.logging.Logger;

/**
 * Renders translated MiniMessage strings for a viewer. Messages never carry a plugin name prefix;
 * semantic tags such as {@code <success>} and {@code <error>} map to colours configured in config.yml.
 */
public final class Messages {

    private final Logger logger;
    private final MiniMessage miniMessage = MiniMessage.miniMessage();
    private final Map<UUID, String> chosenLocales = new ConcurrentHashMap<>();
    private final Set<String> reportedMissing = ConcurrentHashMap.newKeySet();
    private final List<Consumer<UUID>> localeListeners = new CopyOnWriteArrayList<>();

    private volatile LanguageStore store;
    private volatile String serverLocale = Locales.FALLBACK;
    private volatile String forcedLocale = "";
    private volatile boolean detectClientLocale = true;
    private volatile TagResolver styles = TagResolver.empty();

    public Messages(Logger logger, LanguageStore store) {
        this.logger = logger;
        this.store = store;
    }

    public void apply(LanguageStore store, String serverLocale, String forcedLocale, boolean detectClientLocale,
                      Map<String, String> styleDefinitions) {
        this.store = store;
        this.serverLocale = serverLocale;
        this.forcedLocale = forcedLocale == null ? "" : forcedLocale;
        this.detectClientLocale = detectClientLocale;
        this.styles = buildStyles(styleDefinitions);
        this.reportedMissing.clear();
        localeListeners.forEach(listener -> listener.accept(null));
    }

    /**
     * Called after a player's language choice changes, with their id, and after the language settings or files
     * change, with null for everyone.
     */
    public void onLocaleChange(Consumer<UUID> listener) {
        localeListeners.add(listener);
    }

    public LanguageStore store() {
        return store;
    }

    public String serverLocale() {
        return serverLocale;
    }

    public List<String> availableLocales() {
        return store.locales();
    }

    public void setChosenLocale(UUID player, String locale) {
        if (locale == null || locale.isEmpty()) {
            chosenLocales.remove(player);
        } else {
            chosenLocales.put(player, locale);
        }
        localeListeners.forEach(listener -> listener.accept(player));
    }

    public String chosenLocale(UUID player) {
        return chosenLocales.get(player);
    }

    public void forget(UUID player) {
        chosenLocales.remove(player);
    }

    public String localeOf(CommandSender sender) {
        if (sender instanceof Player player) {
            return localeOf(player.getUniqueId(), Locales.of(player.locale()));
        }
        return forcedLocale.isEmpty() ? serverLocale : forcedLocale;
    }

    /**
     * The language of a player who may still be connecting: the forced language, else their own choice, else the
     * language their client reports (when detection is on), else the server language. Safe to call from any thread.
     *
     * @param clientLocale the client's language code such as {@code ko_kr}, may be null or empty
     */
    public String localeOf(UUID player, String clientLocale) {
        if (!forcedLocale.isEmpty()) {
            return forcedLocale;
        }
        String chosen = chosenLocales.get(player);
        if (chosen != null) {
            return chosen;
        }
        if (detectClientLocale && clientLocale != null && !clientLocale.isEmpty()) {
            return Locales.resolve(clientLocale, availableLocales()).orElse(serverLocale);
        }
        return serverLocale;
    }

    public String raw(String locale, String key) {
        String value = store.find(locale, key);
        if (value == null && !locale.equals(serverLocale)) {
            value = store.find(serverLocale, key);
        }
        if (value == null && !Locales.FALLBACK.equals(serverLocale)) {
            value = store.find(Locales.FALLBACK, key);
        }
        if (value == null) {
            if (reportedMissing.add(key)) {
                logger.warning("Missing translation key '" + key + "'");
            }
            return null;
        }
        return value;
    }

    public boolean has(String key) {
        return store.find(Locales.FALLBACK, key) != null || store.find(serverLocale, key) != null;
    }

    public Component render(String locale, String key, TagResolver... resolvers) {
        String value = raw(locale, key);
        if (value == null) {
            return Component.text(key);
        }
        return deserialize(value, resolvers);
    }

    public Component render(CommandSender viewer, String key, TagResolver... resolvers) {
        return render(localeOf(viewer), key, resolvers);
    }

    public Component deserialize(String miniMessageText, TagResolver... resolvers) {
        TagResolver all = TagResolver.builder().resolver(styles).resolvers(resolvers).build();
        return miniMessage.deserialize(miniMessageText, all);
    }

    /** Renders a multi-line entry, one component per line, with italics disabled for item lore. */
    public List<Component> lines(CommandSender viewer, String key, TagResolver... resolvers) {
        String value = raw(localeOf(viewer), key);
        if (value == null) {
            return List.of(Component.text(key));
        }
        List<Component> lines = new ArrayList<>();
        for (String line : value.split("\n", -1)) {
            lines.add(deserialize(line, resolvers).decoration(TextDecoration.ITALIC, false));
        }
        return lines;
    }

    public String plain(CommandSender viewer, String key, TagResolver... resolvers) {
        return PlainTextComponentSerializer.plainText().serialize(render(viewer, key, resolvers));
    }

    public void send(CommandSender viewer, String key, TagResolver... resolvers) {
        viewer.sendMessage(render(viewer, key, resolvers));
    }

    public void actionBar(Player viewer, String key, TagResolver... resolvers) {
        viewer.sendActionBar(render(viewer, key, resolvers));
    }

    static TagResolver buildStyles(Map<String, String> definitions) {
        TagResolver.Builder builder = TagResolver.builder();
        for (Map.Entry<String, String> entry : definitions.entrySet()) {
            builder.tag(entry.getKey(), Tag.styling(style -> style.merge(parseStyle(entry.getValue()))));
        }
        return builder.build();
    }

    /** Parses a space separated style such as {@code "#55FF55 bold"} or {@code "gray"}. */
    public static Style parseStyle(String definition) {
        Style.Builder style = Style.style();
        if (definition == null) {
            return style.build();
        }
        for (String token : definition.trim().split("\s+")) {
            String lower = token.toLowerCase(Locale.ROOT);
            if (lower.isEmpty()) {
                continue;
            }
            TextColor color = lower.startsWith("#") ? TextColor.fromHexString(lower) : NamedTextColor.NAMES.value(lower);
            if (color != null) {
                style.color(color);
                continue;
            }
            TextDecoration decoration = TextDecoration.NAMES.value(lower);
            if (decoration != null) {
                style.decoration(decoration, true);
            }
        }
        return style.build();
    }
}
