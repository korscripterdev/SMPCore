package team.korscripterdev.smpcore.integration;

import org.bukkit.plugin.ServicePriority;

import java.util.Locale;
import java.util.Optional;

/**
 * How SMPCore treats another plugin that offers the same kind of service.
 *
 * <ul>
 *   <li>{@code AUTO}: offer SMPCore's service, but never in front of one another plugin already offers.</li>
 *   <li>{@code INTERNAL}: only SMPCore's service, in front of every other one.</li>
 *   <li>{@code PREFER_INTERNAL}: SMPCore's service in front of others that use the normal priority.</li>
 *   <li>{@code PREFER_EXTERNAL}: SMPCore's service only as a fallback when nothing else is there.</li>
 *   <li>{@code EXTERNAL}: leave the service to other plugins.</li>
 *   <li>{@code DISABLED}: no contact with the other plugin at all.</li>
 * </ul>
 */
public enum IntegrationPolicy {
    AUTO, INTERNAL, EXTERNAL, PREFER_INTERNAL, PREFER_EXTERNAL, DISABLED;

    /**
     * The Bukkit service priority SMPCore registers its own provider with, or empty when it should not register
     * one. The services manager hands out the provider with the highest priority.
     */
    public Optional<ServicePriority> providerPriority() {
        return switch (this) {
            case INTERNAL -> Optional.of(ServicePriority.Highest);
            case PREFER_INTERNAL -> Optional.of(ServicePriority.High);
            case AUTO -> Optional.of(ServicePriority.Low);
            case PREFER_EXTERNAL -> Optional.of(ServicePriority.Lowest);
            case EXTERNAL, DISABLED -> Optional.empty();
        };
    }

    /** Lets config files use any case and dashes, such as {@code prefer-internal}. */
    public static Optional<IntegrationPolicy> parse(String text) {
        if (text == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(valueOf(text.trim().toUpperCase(Locale.ROOT).replace('-', '_')));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
