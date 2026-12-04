package team.korscripterdev.smpcore.command;

import java.util.List;

/**
 * Suggests values for the last (possibly partial) argument of a call. Results are prefix-filtered by the registry.
 */
@FunctionalInterface
public interface Suggester {

    Suggester NONE = call -> List.of();

    List<String> suggest(CommandCall call);
}
