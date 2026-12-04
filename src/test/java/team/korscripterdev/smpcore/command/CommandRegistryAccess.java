package team.korscripterdev.smpcore.command;

import java.util.List;
import java.util.Map;

/** Exposes package-private checks to tests in other packages. */
public final class CommandRegistryAccess {

    private CommandRegistryAccess() {
    }

    public static List<String> conflicts(Map<String, CommandSettings> settings) {
        return CommandRegistry.conflicts(settings);
    }
}
