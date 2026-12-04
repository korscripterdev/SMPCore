package team.korscripterdev.smpcore.audit;

import java.util.Locale;

public enum LogCategory {
    SYSTEM, ERRORS, COMMANDS, ADMINISTRATION, PERMISSIONS, SETTINGS, ECONOMY, TRANSACTIONS,
    INVENTORY, COMBAT, SECURITY, INTEGRATIONS, DATABASE, BACKUP, AUDIT;

    public String directory() {
        return name().toLowerCase(Locale.ROOT);
    }
}
