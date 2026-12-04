package team.korscripterdev.smpcore.security;

import org.bukkit.configuration.file.YamlConfiguration;
import team.korscripterdev.smpcore.configuration.YamlFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Super administrators from superadmins.yml, identified by UUID. This list is independent of
 * operator status and can only be changed from the console or by editing the file.
 */
public final class SuperAdmins {

    public record Entry(UUID uuid, String name, String note) {
    }

    private final YamlFile file;
    private volatile Map<UUID, Entry> entries = Map.of();
    private volatile boolean grantAllPermissions = true;

    public SuperAdmins(YamlFile file) {
        this.file = file;
    }

    public List<String> load(InputStream defaults) throws Exception {
        file.installDefaults(defaults);
        return apply(file.yaml());
    }

    /** Validates and applies a parsed file. Returns problems; invalid entries are skipped. */
    public List<String> apply(YamlConfiguration yaml) {
        List<String> problems = new ArrayList<>();
        Map<UUID, Entry> parsed = new LinkedHashMap<>();
        for (Map<?, ?> raw : yaml.getMapList("superadmins")) {
            Object uuidValue = raw.get("uuid");
            if (uuidValue == null) {
                problems.add("superadmins.yml: an entry has no uuid");
                continue;
            }
            try {
                UUID uuid = UUID.fromString(String.valueOf(uuidValue).trim());
                Object name = raw.get("name");
                Object note = raw.get("note");
                parsed.put(uuid, new Entry(uuid, name == null ? "" : String.valueOf(name), note == null ? "" : String.valueOf(note)));
            } catch (IllegalArgumentException e) {
                problems.add("superadmins.yml: '" + uuidValue + "' is not a valid UUID");
            }
        }
        this.entries = Map.copyOf(parsed);
        this.grantAllPermissions = yaml.getBoolean("grant-all-smpcore-permissions", true);
        file.replace(yaml);
        return problems;
    }

    public YamlFile file() {
        return file;
    }

    public boolean isSuperAdmin(UUID uuid) {
        return uuid != null && entries.containsKey(uuid);
    }

    public boolean grantsAllPermissions() {
        return grantAllPermissions;
    }

    public Collection<Entry> entries() {
        return entries.values();
    }

    public synchronized boolean add(UUID uuid, String name, String note) throws IOException {
        if (entries.containsKey(uuid)) {
            return false;
        }
        Map<UUID, Entry> copy = new LinkedHashMap<>(entries);
        copy.put(uuid, new Entry(uuid, name, note));
        write(copy);
        return true;
    }

    public synchronized boolean remove(UUID uuid) throws IOException {
        if (!entries.containsKey(uuid)) {
            return false;
        }
        Map<UUID, Entry> copy = new LinkedHashMap<>(entries);
        copy.remove(uuid);
        write(copy);
        return true;
    }

    private void write(Map<UUID, Entry> updated) throws IOException {
        List<Map<String, Object>> list = new ArrayList<>();
        for (Entry entry : updated.values()) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("uuid", entry.uuid().toString());
            map.put("name", entry.name());
            if (!entry.note().isEmpty()) {
                map.put("note", entry.note());
            }
            list.add(map);
        }
        file.yaml().set("superadmins", list);
        file.save();
        this.entries = Map.copyOf(updated);
    }
}
