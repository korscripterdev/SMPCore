package team.korscripterdev.smpcore.feature.combat;

import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Decides which commands a player in combat may run.
 *
 * <ul>
 *     <li>BLACKLIST: everything except the listed commands</li>
 *     <li>WHITELIST: only the listed commands</li>
 *     <li>BLOCK_ALL / ALLOW_ALL: no commands / every command</li>
 *     <li>PERMISSION: only commands the player has {@code smpcore.combat.command.<name>} for</li>
 *     <li>CUSTOM: per-command allow/deny rules with a default</li>
 * </ul>
 * A command is matched by the label typed (without a namespace such as {@code minecraft:}) and, for SMPCore
 * commands, also by every other label of the same command, so blocking {@code home} also blocks {@code h}.
 */
final class CommandPolicy {

    enum Mode { BLACKLIST, WHITELIST, BLOCK_ALL, ALLOW_ALL, PERMISSION, CUSTOM }

    static final String PERMISSION_PREFIX = "smpcore.combat.command.";

    private final Mode mode;
    private final Set<String> listed;
    private final Map<String, Boolean> rules;
    private final boolean customDefault;

    CommandPolicy(Mode mode, Collection<String> listed, Map<String, Boolean> rules, boolean customDefault) {
        this.mode = mode;
        this.listed = listed.stream().map(CommandPolicy::normalise).collect(Collectors.toUnmodifiableSet());
        this.rules = rules.entrySet().stream().collect(Collectors.toUnmodifiableMap(e -> normalise(e.getKey()), Map.Entry::getValue,
                (x, y) -> y));
        this.customDefault = customDefault;
    }

    Mode mode() {
        return mode;
    }

    /** Lower case without a leading slash or a namespace. */
    static String normalise(String label) {
        String value = label.toLowerCase(Locale.ROOT).trim();
        if (value.startsWith("/")) {
            value = value.substring(1);
        }
        int colon = value.indexOf(':');
        return colon >= 0 ? value.substring(colon + 1) : value;
    }

    /**
     * @param labels     the typed label first, then any other labels of the same command
     * @param permission checks a permission node for the player
     */
    boolean allowed(java.util.List<String> labels, Predicate<String> permission) {
        java.util.List<String> names = labels.stream().map(CommandPolicy::normalise).distinct().toList();
        return switch (mode) {
            case ALLOW_ALL -> true;
            case BLOCK_ALL -> false;
            case BLACKLIST -> names.stream().noneMatch(listed::contains);
            case WHITELIST -> names.stream().anyMatch(listed::contains);
            case PERMISSION -> names.stream().anyMatch(name -> permission.test(PERMISSION_PREFIX + name));
            case CUSTOM -> {
                for (String name : names) {
                    Boolean rule = rules.get(name);
                    if (rule != null) {
                        yield rule;
                    }
                }
                yield customDefault;
            }
        };
    }
}
