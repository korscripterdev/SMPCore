package team.korscripterdev.smpcore.command;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Dispatches the first argument to a subcommand. Each subcommand has a full name and short forms.
 */
public final class SubcommandRouter implements CommandHandler, Suggester {

    private record Route(String name, List<String> shorts, String permission, String usage,
                         CommandHandler handler, Suggester suggester) {
    }

    private final Map<String, Route> byLabel = new LinkedHashMap<>();
    private final List<Route> routes = new ArrayList<>();
    private CommandHandler fallback;

    public SubcommandRouter route(String name, List<String> shorts, String permission, String usage,
                                  CommandHandler handler, Suggester suggester) {
        Route route = new Route(name, List.copyOf(shorts), permission, usage, handler, suggester);
        routes.add(route);
        register(name, route);
        for (String alias : shorts) {
            register(alias, route);
        }
        return this;
    }

    public SubcommandRouter route(String name, List<String> shorts, String permission, String usage, CommandHandler handler) {
        return route(name, shorts, permission, usage, handler, Suggester.NONE);
    }

    private void register(String label, Route route) {
        Route previous = byLabel.putIfAbsent(label.toLowerCase(Locale.ROOT), route);
        if (previous != null) {
            throw new IllegalStateException("Subcommand label '" + label + "' is used by " + previous.name() + " and " + route.name());
        }
    }

    /** Handler used when no subcommand is given. */
    public SubcommandRouter fallback(CommandHandler handler) {
        this.fallback = handler;
        return this;
    }

    public List<String> names() {
        return routes.stream().map(Route::name).toList();
    }

    @Override
    public void execute(CommandCall call) throws CommandFailure {
        if (call.size() == 0) {
            if (fallback != null) {
                fallback.execute(call);
                return;
            }
            throw usageOf(call);
        }
        Route route = byLabel.get(call.arg(0).toLowerCase(Locale.ROOT));
        if (route == null || !call.has(route.permission())) {
            if (fallback != null && route == null) {
                fallback.execute(call);
                return;
            }
            throw usageOf(call);
        }
        route.handler().execute(call.shift(route.usage()));
    }

    private CommandFailure usageOf(CommandCall call) {
        List<String> visible = routes.stream().filter(r -> call.has(r.permission())).map(Route::name).toList();
        return new CommandFailure("command.usage", net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed(
                "usage", "/" + call.label() + " <" + String.join("|", visible) + ">"));
    }

    @Override
    public List<String> suggest(CommandCall call) {
        if (call.size() <= 1) {
            List<String> out = new ArrayList<>();
            for (Route route : routes) {
                if (call.has(route.permission())) {
                    out.add(route.name());
                    out.addAll(route.shorts());
                }
            }
            return out;
        }
        Route route = byLabel.get(call.arg(0).toLowerCase(Locale.ROOT));
        if (route == null || !call.has(route.permission())) {
            return List.of();
        }
        return route.suggester().suggest(call.shift(route.usage()));
    }
}
