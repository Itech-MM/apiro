package io.github.itech_mm.apiro.ui.editor;

import io.github.itech_mm.apiro.service.variables.DynamicVariables;
import io.github.itech_mm.apiro.service.variables.VariableResolver;
import io.github.itech_mm.apiro.service.variables.VariableScope;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;

public final class VariablePreview {

    public enum Status {
        RESOLVED,
        DYNAMIC,
        MISSING
    }

    public record Reference(int start, int end, String name, Status status, String displayValue, boolean secret) {
    }

    public record Inspection(String resolvedText, List<Reference> references, List<String> missingNames) {

        public boolean hasVariables() {
            return !references.isEmpty();
        }

        public boolean hasMissing() {
            return !missingNames.isEmpty();
        }
    }

    private static final int MAX_DEPTH = 8;
    private static final String MASKED_SECRET = "••••••";
    private static volatile Set<String> secretNames = Set.of();

    private VariablePreview() {
    }

    public static void setSecretVariables(Collection<String> names) {
        if (names == null || names.isEmpty()) {
            secretNames = Set.of();
            return;
        }
        Set<String> copy = new LinkedHashSet<>();
        for (String name : names) {
            if (name != null && !name.isBlank()) {
                copy.add(name.trim());
            }
        }
        secretNames = Collections.unmodifiableSet(copy);
    }

    public static Set<String> secretVariables() {
        return secretNames;
    }

    public static boolean isDefined(String name) {
        return name != null && (VariableScope.current().containsKey(name) || DynamicVariables.isKnown(name));
    }

    public static Inspection inspect(String text) {
        return inspect(text, VariableScope.current(), Set.copyOf(DynamicVariables.names()), secretNames);
    }

    public static Inspection inspect(String text, Map<String, String> scope, Set<String> dynamicNames,
            Set<String> secrets) {
        if (text == null || text.indexOf("${") < 0) {
            return new Inspection(text == null ? "" : text, List.of(), List.of());
        }
        Map<String, String> safeScope = scope == null ? Map.of() : scope;
        Set<String> safeDynamic = dynamicNames == null ? Set.of() : dynamicNames;
        Set<String> safeSecrets = secrets == null ? Set.of() : secrets;

        List<Reference> references = new ArrayList<>();
        Set<String> missingSet = new LinkedHashSet<>();
        StringBuilder out = new StringBuilder();
        Matcher matcher = VariableResolver.REFERENCE.matcher(text);
        int last = 0;

        while (matcher.find()) {
            String name = matcher.group(1);
            out.append(text, last, matcher.start());
            if (safeScope.containsKey(name)) {
                boolean isSecret = safeSecrets.contains(name);
                String resolved = isSecret
                        ? MASKED_SECRET
                        : resolveValue(safeScope.get(name), safeScope, safeDynamic, safeSecrets, 1);
                references.add(new Reference(matcher.start(), matcher.end(), name, Status.RESOLVED, resolved, isSecret));
                out.append(resolved);
            } else if (safeDynamic.contains(name)) {
                references.add(new Reference(matcher.start(), matcher.end(), name, Status.DYNAMIC,
                        "<dynamic on send>", false));
                out.append(matcher.group());
            } else {
                references.add(new Reference(matcher.start(), matcher.end(), name, Status.MISSING, "", false));
                missingSet.add(name);
                out.append(matcher.group());
            }
            last = matcher.end();
        }
        out.append(text, last, text.length());
        return new Inspection(out.toString(), List.copyOf(references), List.copyOf(missingSet));
    }

    public static String formatTooltip(String text) {
        Inspection result = inspect(text);
        if (!result.hasVariables()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        if (!result.resolvedText().equals(text)) {
            sb.append("Preview: ").append(truncate(result.resolvedText(), 140));
        }
        Set<String> seen = new LinkedHashSet<>();
        for (Reference ref : result.references()) {
            if (!seen.add(ref.name())) {
                continue;
            }
            if (!sb.isEmpty()) {
                sb.append('\n');
            }
            switch (ref.status()) {
                case RESOLVED -> {
                    String shown = ref.secret() ? MASKED_SECRET + " (secret)"
                            : ref.displayValue().isEmpty() ? "(empty)" : truncate(ref.displayValue(), 96);
                    sb.append("${").append(ref.name()).append("} = ").append(shown);
                }
                case DYNAMIC -> sb.append("${").append(ref.name()).append("} -> Dynamic (generated on send)");
                case MISSING -> sb.append("${").append(ref.name()).append("} -> Undefined variable");
            }
        }
        return sb.toString();
    }

    public static String formatUrlSummary(Inspection inspection) {
        if (inspection == null || !inspection.hasVariables()) {
            return "";
        }
        if (inspection.hasMissing()) {
            return "Undefined: " + String.join(", ", inspection.missingNames())
                    + "   |   " + truncate(inspection.resolvedText(), 140);
        }
        return truncate(inspection.resolvedText(), 180);
    }

    private static String resolveValue(String raw, Map<String, String> scope, Set<String> dynamicNames,
            Set<String> secrets, int depth) {
        if (raw == null) {
            return "";
        }
        if (depth >= MAX_DEPTH || raw.indexOf("${") < 0) {
            return raw;
        }
        Matcher matcher = VariableResolver.REFERENCE.matcher(raw);
        StringBuilder out = new StringBuilder();
        int last = 0;
        while (matcher.find()) {
            String name = matcher.group(1);
            out.append(raw, last, matcher.start());
            if (scope.containsKey(name)) {
                if (secrets.contains(name)) {
                    out.append(MASKED_SECRET);
                } else {
                    out.append(resolveValue(scope.get(name), scope, dynamicNames, secrets, depth + 1));
                }
            } else {
                out.append(matcher.group());
            }
            last = matcher.end();
        }
        out.append(raw, last, raw.length());
        return out.toString();
    }

    private static String truncate(String text, int max) {
        if (text == null || text.length() <= max) {
            return text == null ? "" : text;
        }
        return text.substring(0, Math.max(0, max - 1)) + "…";
    }
}
