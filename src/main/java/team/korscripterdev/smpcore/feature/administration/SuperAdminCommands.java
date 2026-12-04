package team.korscripterdev.smpcore.feature.administration;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.ConsoleCommandSender;
import team.korscripterdev.smpcore.audit.LogCategory;
import team.korscripterdev.smpcore.command.CommandCall;
import team.korscripterdev.smpcore.command.CommandFailure;
import team.korscripterdev.smpcore.command.Suggester;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.player.KnownPlayer;
import team.korscripterdev.smpcore.security.SuperAdmins;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Super administrators can be listed in game but only added or removed from the console, so nobody can
 * promote themselves through a command.
 */
final class SuperAdminCommands implements Suggester {

    private final SMPCore core;

    SuperAdminCommands(SMPCore core) {
        this.core = core;
    }

    void execute(CommandCall call) throws CommandFailure {
        String action = call.argOr(0, "list").toLowerCase(Locale.ROOT);
        switch (action) {
            case "list", "ls" -> {
                call.reply("admin.superadmin.header", Placeholder.unparsed("count", String.valueOf(core.superAdmins().entries().size())));
                for (SuperAdmins.Entry entry : core.superAdmins().entries()) {
                    call.reply("admin.superadmin.entry", Placeholder.unparsed("player", entry.name().isEmpty() ? "?" : entry.name()),
                            Placeholder.unparsed("uuid", entry.uuid().toString()));
                }
            }
            case "add", "remove", "rm" -> {
                if (!(call.sender() instanceof ConsoleCommandSender)) {
                    core.audit().log(LogCategory.SECURITY, call.sender().getName(), "superadmin " + action + " attempt", call.joinFrom(1));
                    throw new CommandFailure("admin.superadmin.console-only");
                }
                call.requireSize(2);
                UUID uuid;
                String name;
                try {
                    uuid = UUID.fromString(call.arg(1));
                    name = core.players().byId(uuid).map(KnownPlayer::name).orElse("");
                } catch (IllegalArgumentException e) {
                    KnownPlayer known = call.known(1);
                    uuid = known.uuid();
                    name = known.name();
                }
                boolean changed;
                try {
                    changed = action.equals("add") ? core.superAdmins().add(uuid, name, "added from console")
                            : core.superAdmins().remove(uuid);
                } catch (Exception e) {
                    throw new CommandFailure("command.internal-error");
                }
                core.audit().log(LogCategory.SECURITY, "console", "superadmin " + action, uuid + " " + name);
                core.commands().refreshClients();
                String key = action.equals("add") ? (changed ? "admin.superadmin.added" : "admin.superadmin.already")
                        : (changed ? "admin.superadmin.removed" : "admin.superadmin.not-listed");
                call.reply(key, Placeholder.unparsed("player", name.isEmpty() ? uuid.toString() : name));
            }
            default -> throw call.usage();
        }
    }

    @Override
    public List<String> suggest(CommandCall call) {
        if (call.size() <= 1) {
            return call.sender() instanceof ConsoleCommandSender ? List.of("list", "add", "remove") : List.of("list");
        }
        if (call.size() == 2 && call.sender() instanceof ConsoleCommandSender) {
            return List.copyOf(core.players().names());
        }
        return List.of();
    }
}
