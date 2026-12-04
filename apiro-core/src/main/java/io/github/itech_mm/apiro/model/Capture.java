package io.github.itech_mm.apiro.model;

public record Capture(String name, Extractor.Source source, String expression, Store store, boolean enabled,
                      String lifetime) {

    public enum Store {
        SESSION, ENVIRONMENT
    }

    public Capture {
        name = name == null ? "" : name.trim();
        source = source == null ? Extractor.Source.JSON_PATH : source;
        expression = expression == null ? "" : expression;
        store = store == null ? Store.SESSION : store;
        lifetime = lifetime == null ? "" : lifetime.trim();
    }

    public Capture(String name, Extractor.Source source, String expression, Store store, boolean enabled) {
        this(name, source, expression, store, enabled, "");
    }

    public static Capture of(String name, Extractor.Source source, String expression) {
        return new Capture(name, source, expression, Store.SESSION, true);
    }

    public Extractor extractor() {
        return new Extractor(name, source, expression);
    }
}
