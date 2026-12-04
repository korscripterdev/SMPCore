package team.korscripterdev.smpcore.command;

import org.bukkit.command.CommandSender;

/**
 * A rule another module adds to command execution, for example blocking commands during combat.
 */
@FunctionalInterface
public interface CommandGuard {

    /** @return a failure to stop the command, or {@code null} to allow it */
    CommandFailure check(CommandSender sender, CommandSpec spec);
}
