package team.korscripterdev.smpcore.placeholder;

import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import team.korscripterdev.smpcore.localization.Messages;
import team.korscripterdev.smpcore.registry.FeatureRegistry;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Values that modules offer to scoreboards, tab lists and other plugins, such as {@code economy_balance}.
 * PlaceholderAPI shows them as {@code %smpcore_economy_balance%}.
 *
 * <p>Sources may be asked from any thread, so they only read thread-safe state; values that come from the
 * database go through {@link AsyncValues}. A placeholder whose feature is switched off is treated as unknown, like
 * the placeholders of a disabled module, which removes its own: text containing it is left as it is.
 */
public final class PlaceholderRegistry {

    /** Gives the value for a player (null when there is none, such as a server-wide value) and an argument. */
    @FunctionalInterface
    public interface Source {
        /** @return the value, or null when there is none */
        String resolve(OfflinePlayer player, String argument);
    }

    /**
     * @param name     lower case, words joined with underscores, such as {@code economy_balance}
     * @param feature  full feature id that must be active
     * @param argument what may follow the name after an underscore, shown in the list; empty for none
     */
    public record Entry(String name, String module, String feature, String argument, boolean needsPlayer,
                        Source source) {
    }

    public record Match(Entry entry, String argument) {
    }

    public static final String PREFIX = "smpcore_";
    private static final Pattern IN_TEXT = Pattern.compile("%smpcore_([a-z0-9_.:-]+)%", Pattern.CASE_INSENSITIVE);

    private final ConcurrentMap<String, Entry> entries = new ConcurrentHashMap<>();
    private final Predicate<String> featureActive;
    private final Messages messages;
    private final Logger logger;
    private volatile long refreshMillis = 5_000;

    public PlaceholderRegistry(FeatureRegistry features, Messages messages, Logger logger) {
        this(features::isActive, messages, logger);
    }

    PlaceholderRegistry(Predicate<String> featureActive, Messages messages, Logger logger) {
        this.featureActive = featureActive;
        this.messages = messages;
        this.logger = logger;
    }

    /** @return what removes the placeholder again; pass it to the module context's onClose */
    public Runnable register(Entry entry) {
        if (!entry.name().equals(entry.name().toLowerCase(Locale.ROOT)) || entry.name().isBlank()) {
            throw new IllegalArgumentException("Placeholder names are lower case: " + entry.name());
        }
        Entry previous = entries.putIfAbsent(entry.name(), entry);
        if (previous != null) {
            throw new IllegalStateException("Placeholder " + entry.name() + " is already registered by " + previous.module());
        }
        return () -> entries.remove(entry.name(), entry);
    }

    /** Shortcut for a placeholder that needs a player and has no argument. */
    public Runnable register(String module, String name, String featureSuffix, Source source) {
        return register(new Entry(name, module, module + "." + featureSuffix, "", true, source));
    }

    public List<Entry> all() {
        List<Entry> list = new ArrayList<>(entries.values());
        list.sort(Comparator.comparing(Entry::name));
        return list;
    }

    /** Finds the placeholder for {@code params}: the exact name, or the longest name followed by {@code _argument}. */
    public Optional<Match> find(String params) {
        if (params == null || params.isEmpty()) {
            return Optional.empty();
        }
        String key = params.toLowerCase(Locale.ROOT);
        Entry exact = entries.get(key);
        if (exact != null) {
            return Optional.of(new Match(exact, ""));
        }
        // keep the argument's own case: currency and player names may depend on it
        for (int cut = key.lastIndexOf('_'); cut > 0; cut = key.lastIndexOf('_', cut - 1)) {
            Entry entry = entries.get(key.substring(0, cut));
            if (entry != null && !entry.argument().isEmpty()) {
                return Optional.of(new Match(entry, params.substring(cut + 1)));
            }
        }
        return Optional.empty();
    }

    /**
     * The value for {@code params} (without the {@code smpcore_} prefix), or null when there is no such
     * placeholder, its feature is off, or it needs a player and none was given.
     */
    public String resolve(OfflinePlayer player, String params) {
        Optional<Match> match = find(params);
        if (match.isEmpty()) {
            return null;
        }
        Entry entry = match.get().entry();
        if (!featureActive.test(entry.feature()) || entry.needsPlayer() && player == null) {
            return null;
        }
        try {
            String value = entry.source().resolve(player, match.get().argument());
            return value == null ? "" : value;
        } catch (RuntimeException e) {
            logger.log(Level.WARNING, "Placeholder " + entry.name() + " failed", e);
            return "";
        }
    }

    /** Replaces every {@code %smpcore_...%} in {@code text}; unknown ones are left as they are. */
    public String apply(OfflinePlayer player, String text) {
        return apply(player, text, UnaryOperator.identity());
    }

    /**
     * Like {@link #apply(OfflinePlayer, String)}, with each value passed through {@code escape} first, for
     * example to keep a value from being read as MiniMessage tags.
     */
    public String apply(OfflinePlayer player, String text, UnaryOperator<String> escape) {
        Matcher matcher = IN_TEXT.matcher(text);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String value = resolve(player, matcher.group(1));
            matcher.appendReplacement(out, Matcher.quoteReplacement(value == null ? matcher.group() : escape.apply(value)));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    /** How long database values are kept before they are read again. Set from the placeholders module's config. */
    public long refreshMillis() {
        return refreshMillis;
    }

    public void refreshMillis(long millis) {
        this.refreshMillis = Math.max(250, millis);
    }

    /** A translated word for placeholders, such as yes and no, in the player's language, as plain text. */
    public String text(OfflinePlayer player, String key) {
        String locale = player == null ? messages.serverLocale()
                : player instanceof Player online ? messages.localeOf(online)
                : messages.localeOf(player.getUniqueId(), null);
        return PlainTextComponentSerializer.plainText().serialize(messages.render(locale, key));
    }

    public String yesNo(OfflinePlayer player, boolean value) {
        return text(player, value ? "placeholder.yes-word" : "placeholder.no-word");
    }

    /** Shown while a database value is read for the first time. */
    public String loading(OfflinePlayer player) {
        return text(player, "placeholder.loading");
    }
}
