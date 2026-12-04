package team.korscripterdev.smpcore.util;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Lists files packaged in the plugin jar, used to install default language and module files.
 */
public final class BundledResources {

    private final Path jar;
    private final ClassLoader loader;

    public BundledResources(Path jar, ClassLoader loader) {
        this.jar = jar;
        this.loader = loader;
    }

    public List<String> list(String prefix) throws IOException {
        List<String> entries = new ArrayList<>();
        try (JarFile file = new JarFile(jar.toFile())) {
            Enumeration<JarEntry> all = file.entries();
            while (all.hasMoreElements()) {
                JarEntry entry = all.nextElement();
                if (!entry.isDirectory() && entry.getName().startsWith(prefix)) {
                    entries.add(entry.getName());
                }
            }
        }
        entries.sort(null);
        return entries;
    }

    public InputStream open(String path) {
        return loader.getResourceAsStream(path);
    }
}
