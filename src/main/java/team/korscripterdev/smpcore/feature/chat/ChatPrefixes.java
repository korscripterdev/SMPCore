package team.korscripterdev.smpcore.feature.chat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import team.korscripterdev.smpcore.configuration.SettingsReader;
import team.korscripterdev.smpcore.integration.IntegrationPolicy;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * Prefix, suffix and group of a player for chat lines and placeholders. They come from SMPCore's own list in
 * the chat config, from LuckPerms, or from whatever permission plugin Vault's chat service offers; the policy
 * decides which. Safe to call from the async chat thread.
 */
final class ChatPrefixes {

    record Meta(String prefix, String suffix, String group) {
        static final Meta EMPTY = new Meta("", "", "");

        Meta {
            prefix = prefix == null ? "" : prefix;
            suffix = suffix == null ? "" : suffix;
            group = group == null ? "" : group;
        }

        boolean isEmpty() {
            return prefix.isEmpty() && suffix.isEmpty() && group.isEmpty();
        }
    }

    /** One entry of SMPCore's own list: players with the permission get these values. */
    record Own(String permission, Meta meta) {
    }

    enum External { AUTO, LUCKPERMS, VAULT }

    record Settings(IntegrationPolicy policy, External external, List<Own> own) {
        static Settings read(SettingsReader r) {
            String raw = r.string("prefixes.policy", "AUTO");
            IntegrationPolicy policy = IntegrationPolicy.parse(raw).orElseGet(() -> {
                r.problems().add("prefixes.policy '" + raw + "' is not one of AUTO, INTERNAL, EXTERNAL, PREFER_INTERNAL, "
                        + "PREFER_EXTERNAL, DISABLED");
                return IntegrationPolicy.AUTO;
            });
            External external = r.enumValue("prefixes.external", External.class, External.AUTO);
            List<Own> own = new ArrayList<>();
            ConfigurationSection section = r.section() == null ? null : r.section().getConfigurationSection("prefixes.own");
            if (section != null) {
                for (String id : section.getKeys(false)) {
                    SettingsReader e = r.child("prefixes.own." + id);
                    String permission = e.string("permission", "smpcore.chat.prefix." + id.toLowerCase(Locale.ROOT));
                    own.add(new Own(permission, new Meta(e.string("prefix", ""), e.string("suffix", ""), e.string("group", id))));
                }
            }
            return new Settings(policy, external, List.copyOf(own));
        }
    }

    /** Where the value came from, for {@code /chatprefix}. */
    enum Source { NONE, OWN, LUCKPERMS, VAULT, MIXED }

    record Resolved(Meta meta, Source source) {
    }

    private static final Pattern LEGACY_AMPERSAND = Pattern.compile("&([0-9a-fk-orA-FK-OR]|#[0-9a-fA-F]{6})");
    private static final LegacyComponentSerializer AMPERSAND = LegacyComponentSerializer.builder().character('&')
            .hexColors().useUnusualXRepeatedCharacterHexFormat().build();
    private static final LegacyComponentSerializer AMPERSAND_HEX = LegacyComponentSerializer.builder().character('&')
            .hexColors().build();
    private static final LegacyComponentSerializer SECTION = LegacyComponentSerializer.legacySection();

    private final Logger logger;
    private final Function<String, Component> miniMessage;
    private final Map<String, Component> parsed = new ConcurrentHashMap<>();
    private volatile Settings settings;

    ChatPrefixes(Logger logger, Function<String, Component> miniMessage, Settings settings) {
        this.logger = logger;
        this.miniMessage = miniMessage;
        this.settings = settings;
    }

    void settings(Settings settings) {
        this.settings = settings;
        parsed.clear();
    }

    Settings settings() {
        return settings;
    }

    Resolved of(Player player) {
        Settings s = settings;
        External source = externalSource(s.external());
        return choose(s.policy(), () -> own(s.own(), player::hasPermission),
                source == null ? null : () -> external(source, player), source == null ? Source.NONE
                        : source == External.LUCKPERMS ? Source.LUCKPERMS : Source.VAULT);
    }

    /** The external plugin that would be asked now, or null when none is installed. */
    External externalSource(External wanted) {
        boolean luckPerms = (wanted == External.AUTO || wanted == External.LUCKPERMS)
                && Bukkit.getPluginManager().isPluginEnabled("LuckPerms");
        if (luckPerms) {
            return External.LUCKPERMS;
        }
        if ((wanted == External.AUTO || wanted == External.VAULT) && Bukkit.getPluginManager().isPluginEnabled("Vault")) {
            try {
                if (VaultChatHook.available()) {
                    return External.VAULT;
                }
            } catch (LinkageError | RuntimeException e) {
                return null;
            }
        }
        return null;
    }

    private Meta external(External source, Player player) {
        try {
            String[] values = source == External.LUCKPERMS ? LuckPermsMeta.meta(player) : VaultChatHook.meta(player);
            return values == null ? Meta.EMPTY : new Meta(values[0], values[1], values[2]);
        } catch (LinkageError | RuntimeException e) {
            logger.warning("Could not read the prefix of " + player.getName() + " from " + source + ": " + e);
            return Meta.EMPTY;
        }
    }

    static Meta own(List<Own> list, Predicate<String> has) {
        for (Own entry : list) {
            if (has.test(entry.permission())) {
                return entry.meta();
            }
        }
        return Meta.EMPTY;
    }

    /**
     * Applies the policy. AUTO takes the external plugin's values whole when one is installed, otherwise
     * SMPCore's own; the PREFER policies fill each empty value of the preferred side from the other.
     *
     * @param external null when no external plugin is installed
     */
    static Resolved choose(IntegrationPolicy policy, java.util.function.Supplier<Meta> own,
                           java.util.function.Supplier<Meta> external, Source externalName) {
        return switch (policy) {
            case DISABLED -> new Resolved(Meta.EMPTY, Source.NONE);
            case INTERNAL -> new Resolved(own.get(), Source.OWN);
            case EXTERNAL -> external == null ? new Resolved(Meta.EMPTY, Source.NONE) : new Resolved(external.get(), externalName);
            case AUTO -> external == null ? new Resolved(own.get(), Source.OWN) : new Resolved(external.get(), externalName);
            case PREFER_INTERNAL -> merge(own.get(), Source.OWN, external == null ? Meta.EMPTY : external.get(), externalName);
            case PREFER_EXTERNAL -> merge(external == null ? Meta.EMPTY : external.get(), externalName, own.get(), Source.OWN);
        };
    }

    private static Resolved merge(Meta first, Source firstName, Meta second, Source secondName) {
        String[] a = {first.prefix(), first.suffix(), first.group()};
        String[] b = {second.prefix(), second.suffix(), second.group()};
        String[] out = new String[3];
        int fromFirst = 0;
        int fromSecond = 0;
        for (int i = 0; i < 3; i++) {
            if (!a[i].isEmpty()) {
                out[i] = a[i];
                fromFirst++;
            } else {
                out[i] = b[i];
                fromSecond += b[i].isEmpty() ? 0 : 1;
            }
        }
        Source source = fromFirst > 0 && fromSecond > 0 ? Source.MIXED : fromFirst > 0 ? firstName
                : fromSecond > 0 ? secondName : Source.NONE;
        return new Resolved(new Meta(out[0], out[1], out[2]), source);
    }

    /**
     * A prefix as a component. Values with {@code &} or {@code §} colour codes (as LuckPerms prefixes usually
     * are, also {@code &#rrggbb}) are read as legacy text, everything else as MiniMessage.
     */
    Component component(String text) {
        if (text.isEmpty()) {
            return Component.empty();
        }
        if (parsed.size() > 1_000) {
            parsed.clear();
        }
        return parsed.computeIfAbsent(text, ChatPrefixes.this::parse);
    }

    private Component parse(String text) {
        if (text.indexOf('§') >= 0) {
            return SECTION.deserialize(text);
        }
        if (LEGACY_AMPERSAND.matcher(text).find()) {
            return text.contains("&x&") ? AMPERSAND.deserialize(text) : AMPERSAND_HEX.deserialize(text);
        }
        return miniMessage.apply(text);
    }

    /** For placeholders: the value with {@code &} colour codes, which most plugins that show placeholders read. */
    String legacy(String text) {
        return text.isEmpty() ? "" : AMPERSAND_HEX.serialize(component(text));
    }
}
