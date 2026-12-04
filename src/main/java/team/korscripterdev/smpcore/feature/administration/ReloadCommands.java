package team.korscripterdev.smpcore.feature.administration;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import team.korscripterdev.smpcore.command.CommandCall;
import team.korscripterdev.smpcore.command.CommandFailure;
import team.korscripterdev.smpcore.command.Suggester;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.lifecycle.ReloadService;
import team.korscripterdev.smpcore.module.SmpModule;
import team.korscripterdev.smpcore.util.Times;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class ReloadCommands implements Suggester {

    private static final List<String> TARGETS = List.of("all", "config", "languages", "commands", "permissions",
            "features", "modules", "module", "validate", "rollback", "status");
    private static final int MAX_LISTED_PROBLEMS = 15;

    private final SMPCore core;
    private final ReloadService reloads;

    ReloadCommands(SMPCore core, ReloadService reloads) {
        this.core = core;
        this.reloads = reloads;
    }

    void execute(CommandCall call) throws CommandFailure {
        String target = call.argOr(0, "all").toLowerCase(Locale.ROOT);
        String actor = call.sender().getName();
        switch (target) {
            case "validate" -> {
                List<String> problems = reloads.validate();
                if (problems.isEmpty()) {
                    call.reply("admin.reload.valid");
                } else {
                    report(call.sender(), "admin.reload.invalid", problems);
                }
            }
            case "status" -> {
                ReloadService.Result last = reloads.lastResult();
                call.reply("admin.reload.status",
                        Placeholder.unparsed("time", reloads.lastReload() == null ? "-" : Times.date(reloads.lastReload().toEpochMilli())),
                        Placeholder.unparsed("problems", last == null ? "0" : String.valueOf(last.problems().size())),
                        Placeholder.unparsed("pending", String.join(", ", core.commands().pendingLabelChanges())));
            }
            case "rollback" -> {
                if (!reloads.canRollback()) {
                    throw new CommandFailure("admin.reload.no-rollback");
                }
                show(call.sender(), reloads.rollback(actor));
            }
            case "module" -> {
                call.requireSize(2);
                String id = call.arg(1).toLowerCase(Locale.ROOT);
                if (core.modules().module(id) == null) {
                    throw new CommandFailure("admin.module.unknown", Placeholder.unparsed("module", id));
                }
                if (!core.modules().isEnabled(id)) {
                    throw new CommandFailure("admin.module.not-enabled", Placeholder.unparsed("module", id));
                }
                List<String> problems = reloads.module(id, actor);
                if (problems.isEmpty()) {
                    call.reply("admin.reload.done", Placeholder.unparsed("target", id));
                } else {
                    report(call.sender(), "admin.reload.warnings", problems);
                }
            }
            default -> {
                ReloadService.Target parsed;
                try {
                    parsed = ReloadService.Target.valueOf(target.toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException e) {
                    throw call.usage();
                }
                show(call.sender(), reloads.reload(parsed, actor), target);
            }
        }
    }

    void reloadFromMenu(Player player) {
        show(player, reloads.reload(ReloadService.Target.ALL, player.getName()), "all");
    }

    private void show(CommandSender sender, ReloadService.Result result) {
        show(sender, result, "all");
    }

    private void show(CommandSender sender, ReloadService.Result result, String target) {
        if (!result.applied()) {
            report(sender, "admin.reload.rejected", result.problems());
            return;
        }
        if (result.problems().isEmpty()) {
            core.messages().send(sender, "admin.reload.done", Placeholder.unparsed("target", target));
        } else {
            report(sender, "admin.reload.warnings", result.problems());
        }
        if (!result.restartRequired().isEmpty()) {
            core.messages().send(sender, "admin.reload.restart", Placeholder.unparsed("items", String.join(", ", result.restartRequired())));
        }
    }

    private void report(CommandSender sender, String key, List<String> problems) {
        core.messages().send(sender, key, Placeholder.unparsed("count", String.valueOf(problems.size())));
        problems.stream().limit(MAX_LISTED_PROBLEMS).forEach(problem ->
                core.messages().send(sender, "admin.reload.problem", Placeholder.unparsed("problem", problem)));
        if (problems.size() > MAX_LISTED_PROBLEMS) {
            core.messages().send(sender, "admin.reload.more", Placeholder.unparsed("count", String.valueOf(problems.size() - MAX_LISTED_PROBLEMS)));
        }
    }

    @Override
    public List<String> suggest(CommandCall call) {
        if (call.size() <= 1) {
            return TARGETS;
        }
        if (call.size() == 2 && call.arg(0).equalsIgnoreCase("module")) {
            List<String> ids = new ArrayList<>();
            for (SmpModule module : core.modules().modules()) {
                ids.add(module.id());
            }
            return ids;
        }
        return List.of();
    }
}
