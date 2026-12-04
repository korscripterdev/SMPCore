package team.korscripterdev.smpcore.command;

@FunctionalInterface
public interface CommandHandler {
    void execute(CommandCall call) throws CommandFailure;
}
