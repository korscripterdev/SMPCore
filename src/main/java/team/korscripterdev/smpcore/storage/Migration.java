package team.korscripterdev.smpcore.storage;

import java.util.List;

/**
 * One schema version of a module. Versions start at 1 and are applied in order exactly once.
 */
public record Migration(int version, List<String> statements) {

    public static Migration of(int version, String... statements) {
        return new Migration(version, List.of(statements));
    }
}
