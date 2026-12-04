package team.korscripterdev.smpcore.feature.administration;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import team.korscripterdev.smpcore.audit.LogCategory;
import team.korscripterdev.smpcore.command.CommandCall;
import team.korscripterdev.smpcore.command.CommandFailure;
import team.korscripterdev.smpcore.command.Suggester;
import team.korscripterdev.smpcore.configuration.YamlFile;
import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.interactive.Button;
import team.korscripterdev.smpcore.interactive.ButtonGroup;
import team.korscripterdev.smpcore.interactive.ButtonRole;
import team.korscripterdev.smpcore.interactive.PageView;
import team.korscripterdev.smpcore.registry.FeatureDefinition;
import team.korscripterdev.smpcore.registry.FeatureDocumentation;
import team.korscripterdev.smpcore.registry.Verification;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class FeatureCommands implements Suggester {

    private static final String TOGGLE = AdministrationModule.P + "features.toggle";
    private static final int PAGE_SIZE = 12;
    private static final String M = AdministrationModule.ID;

    private final SMPCore core;

    FeatureCommands(SMPCore core) {
        this.core = core;
    }

    void execute(CommandCall call) throws CommandFailure {
        String action = call.argOr(0, "stats").toLowerCase(Locale.ROOT);
        switch (action) {
            case "stats", "s" -> stats(call);
            case "list", "ls" -> list(call);
            case "info", "i" -> info(call, feature(call));
            case "enable", "on" -> {
                call.require(TOGGLE);
                toggle(call, feature(call), true);
            }
            case "disable", "off" -> {
                call.require(TOGGLE);
                FeatureDefinition feature = feature(call);
                if (core.interactions().confirmed(call, M, "admin.feature.confirm-disable", Placeholder.unparsed("feature", feature.id()))) {
                    toggle(call, feature, false);
                }
            }
            case "export" -> export(call);
            default -> throw call.usage();
        }
    }

    private FeatureDefinition feature(CommandCall call) throws CommandFailure {
        call.requireSize(2);
        FeatureDefinition feature = core.features().get(call.arg(1).toLowerCase(Locale.ROOT));
        if (feature == null) {
            throw new CommandFailure("admin.feature.unknown", Placeholder.unparsed("feature", call.arg(1)));
        }
        return feature;
    }

    private void stats(CommandCall call) {
        Map<Verification, Integer> verification = core.features().countByVerification();
        call.reply("admin.feature.stats",
                Placeholder.unparsed("total", String.valueOf(core.features().all().size())),
                Placeholder.unparsed("active", String.valueOf(core.features().all().stream().filter(f -> core.features().isActive(f.id())).count())),
                Placeholder.unparsed("server_tested", String.valueOf(verification.get(Verification.SERVER_TESTED))),
                Placeholder.unparsed("unit_tested", String.valueOf(verification.get(Verification.UNIT_TESTED))),
                Placeholder.unparsed("untested", String.valueOf(verification.get(Verification.UNTESTED))));
        core.features().countByModule().forEach((module, count) -> call.sender().sendMessage(core.interactions().link(call.sender(), M,
                core.messages().render(call.sender(), "admin.feature.module-count",
                        Placeholder.unparsed("module", module), Placeholder.unparsed("count", String.valueOf(count))),
                Button.run(ButtonRole.INFO, "interactive.button.view-list", "smpcore", "features", "list", module)
                        .group(ButtonGroup.DETAILS).hover("admin.feature.hover-module", Placeholder.unparsed("module", module)))));
    }

    private void list(CommandCall call) {
        String module = call.size() >= 2 && !call.arg(1).matches("\\d+") ? call.arg(1).toLowerCase(Locale.ROOT) : null;
        int page = 1;
        String last = call.argOr(call.size() - 1, "1");
        if (last.matches("\\d{1,4}")) {
            page = Integer.parseInt(last);
        }
        List<FeatureDefinition> features = module == null ? core.features().all() : core.features().byModule(module);
        PageView view = PageView.of(features.size(), PAGE_SIZE, page);
        call.reply("admin.feature.header", Placeholder.unparsed("page", String.valueOf(view.page())),
                Placeholder.unparsed("pages", String.valueOf(view.pages())));
        for (FeatureDefinition feature : view.slice(features)) {
            call.sender().sendMessage(core.interactions().link(call.sender(), M, core.messages().render(call.sender(),
                            core.features().isActive(feature.id()) ? "admin.feature.entry-on" : "admin.feature.entry-off",
                            Placeholder.unparsed("feature", feature.id()),
                            Placeholder.component("description", core.messages().render(call.sender(), feature.translationKey()))),
                    Button.run(ButtonRole.INFO, "interactive.button.details", "smpcore", "features", "info", feature.id())
                            .group(ButtonGroup.DETAILS).hover("interactive.hover-details")));
        }
        core.interactions().sendPageBar(call.sender(), M, view, "smpcore",
                p -> module == null ? new String[]{"features", "list", String.valueOf(p)}
                        : new String[]{"features", "list", module, String.valueOf(p)}, module);
    }

    private void info(CommandCall call, FeatureDefinition feature) {
        call.reply("admin.feature.info",
                Placeholder.unparsed("feature", feature.id()),
                Placeholder.component("description", core.messages().render(call.sender(), feature.translationKey())),
                Placeholder.unparsed("module", feature.module()),
                Placeholder.unparsed("permission", feature.permission().isEmpty() ? "-" : feature.permission()),
                Placeholder.unparsed("commands", feature.commands().isEmpty() ? "-" : String.join(", ", feature.commands())),
                Placeholder.unparsed("settings", feature.settings().isEmpty() ? "-" : String.join(", ", feature.settings())),
                Placeholder.unparsed("verification", feature.verification().name()),
                Placeholder.component("state", core.messages().render(call.sender(),
                        core.features().isActive(feature.id()) ? "admin.feature.active" : "admin.feature.inactive")));
        boolean disabled = core.features().disabledIds().contains(feature.id());
        core.interactions().sendRow(call.sender(), M,
                Button.run(disabled ? ButtonRole.POSITIVE : ButtonRole.NEGATIVE,
                                disabled ? "interactive.button.enable" : "interactive.button.disable",
                                "smpcore", "features", disabled ? "enable" : "disable", feature.id())
                        .permission(TOGGLE).hover(disabled ? "interactive.hover-enable" : "interactive.hover-disable")
                        .guard(p -> core.features().disabledIds().contains(feature.id()) == disabled),
                Button.run(ButtonRole.INFO, "interactive.button.view-list", "smpcore", "features", "list", feature.module())
                        .group(ButtonGroup.DETAILS).hover("admin.feature.hover-module", Placeholder.unparsed("module", feature.module())));
    }

    private void toggle(CommandCall call, FeatureDefinition feature, boolean enable) throws CommandFailure {
        YamlFile file = new YamlFile(core.dataDirectory().resolve("features.yml"));
        try {
            file.load();
            List<String> disabled = new ArrayList<>(file.yaml().getStringList("disabled"));
            disabled.remove(feature.id());
            if (!enable) {
                disabled.add(feature.id());
            }
            disabled.sort(null);
            file.yaml().set("disabled", disabled);
            file.save();
            core.features().setDisabled(disabled);
        } catch (Exception e) {
            core.logger().warning("Could not save features.yml: " + e.getMessage());
            throw new CommandFailure("command.internal-error");
        }
        core.audit().log(LogCategory.ADMINISTRATION, call.sender().getName(), (enable ? "enable" : "disable") + " feature " + feature.id(), "");
        core.commands().refreshClients();
        call.reply(enable ? "admin.feature.enabled" : "admin.feature.disabled", Placeholder.unparsed("feature", feature.id()));
    }

    private void export(CommandCall call) throws CommandFailure {
        String markdown = FeatureDocumentation.markdown(core.features().all(),
                feature -> core.messages().plain(call.sender(), feature.translationKey()));
        Path file = core.dataDirectory().resolve("reports").resolve("features.md");
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, markdown, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new CommandFailure("command.internal-error");
        }
        call.reply("admin.feature.exported", Placeholder.unparsed("file", core.dataDirectory().relativize(file).toString()));
    }

    @Override
    public List<String> suggest(CommandCall call) {
        if (call.size() <= 1) {
            return List.of("stats", "list", "info", "enable", "disable", "export");
        }
        if (call.size() == 2) {
            String action = call.arg(0).toLowerCase(Locale.ROOT);
            if (action.equals("list") || action.equals("ls")) {
                return List.copyOf(core.features().countByModule().keySet());
            }
            String typed = call.last().toLowerCase(Locale.ROOT);
            return core.features().all().stream().map(FeatureDefinition::id).filter(id -> id.startsWith(typed)).limit(50).toList();
        }
        return List.of();
    }
}
