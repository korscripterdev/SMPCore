package team.korscripterdev.smpcore.lifecycle;

import team.korscripterdev.smpcore.configuration.YamlFile;
import team.korscripterdev.smpcore.util.BundledResources;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.List;
import java.util.logging.Logger;

/**
 * Copies bundled files (languages, module defaults) into the data folder, adding new keys to files the
 * server owner already edited without touching their values.
 */
public final class LanguageInstaller {

    private LanguageInstaller() {
    }

    public static int install(BundledResources resources, Path dataDirectory, String prefix, Logger logger) throws Exception {
        int added = 0;
        List<String> entries = resources.list(prefix);
        for (String entry : entries) {
            if (!entry.endsWith(".yml")) {
                continue;
            }
            YamlFile file = new YamlFile(dataDirectory.resolve(entry));
            try (InputStream in = resources.open(entry)) {
                added += file.installDefaults(in);
            } catch (Exception e) {
                logger.warning("Could not update " + entry + ": " + e.getMessage());
            }
        }
        return added;
    }
}
