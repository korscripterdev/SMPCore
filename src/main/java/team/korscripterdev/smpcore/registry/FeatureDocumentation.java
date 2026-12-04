package team.korscripterdev.smpcore.registry;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Produces the Markdown feature reference from the registry.
 */
public final class FeatureDocumentation {

    private FeatureDocumentation() {
    }

    public static String markdown(List<FeatureDefinition> features, Function<FeatureDefinition, String> description) {
        StringBuilder out = new StringBuilder();
        out.append("# Feature reference\n\n");
        out.append("Generated from the feature registry. ");
        out.append("`UNTESTED` and `UNIT_TESTED` features have not been verified on a running server.\n\n");
        out.append("| Module | Features |\n|---|---:|\n");
        Map<String, Long> counts = new java.util.TreeMap<>();
        features.forEach(f -> counts.merge(f.module(), 1L, Long::sum));
        counts.forEach((module, count) -> out.append("| ").append(module).append(" | ").append(count).append(" |\n"));
        out.append("| **Total** | **").append(features.size()).append("** |\n\n");
        String module = null;
        for (FeatureDefinition feature : features) {
            if (!feature.module().equals(module)) {
                module = feature.module();
                out.append("\n## ").append(module).append("\n\n");
                out.append("| ID | Description | Permission | Commands | Verification |\n|---|---|---|---|---|\n");
            }
            out.append("| `").append(feature.id()).append("` | ")
                    .append(escape(description.apply(feature))).append(" | ")
                    .append(feature.permission().isEmpty() ? "" : "`" + feature.permission() + "`").append(" | ")
                    .append(String.join(", ", feature.commands())).append(" | ")
                    .append(feature.verification()).append(" |\n");
        }
        return out.toString();
    }

    private static String escape(String text) {
        return text == null ? "" : text.replace("|", "\\|").replace("\n", " ");
    }
}
