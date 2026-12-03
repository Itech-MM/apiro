package io.github.itech_mm.apiro.service.compute;

import java.util.List;

public record Parameter(String name, String label, Kind kind, String defaultValue, List<String> choices,
                        boolean advanced) {

    public enum Kind {
        TEXT, CHOICE
    }

    public Parameter {
        defaultValue = defaultValue == null ? "" : defaultValue;
        choices = choices == null ? List.of() : List.copyOf(choices);
    }

    public static Parameter text(String name, String label) {
        return new Parameter(name, label, Kind.TEXT, "", null, false);
    }

    public static Parameter text(String name, String label, String defaultValue) {
        return new Parameter(name, label, Kind.TEXT, defaultValue, null, false);
    }

    public static Parameter choice(String name, String label, String... choices) {
        return new Parameter(name, label, Kind.CHOICE, choices[0], List.of(choices), false);
    }

    public Parameter asAdvanced() {
        return new Parameter(name, label, kind, defaultValue, choices, true);
    }
}
