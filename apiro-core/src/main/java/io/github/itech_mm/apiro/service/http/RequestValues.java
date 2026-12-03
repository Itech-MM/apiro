package io.github.itech_mm.apiro.service.http;

import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.ComputedVariable;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.service.compute.ComputationException;
import io.github.itech_mm.apiro.service.compute.FunctionContext;
import io.github.itech_mm.apiro.service.compute.FunctionRegistry;
import io.github.itech_mm.apiro.service.compute.Inputs;
import io.github.itech_mm.apiro.service.compute.ValueFunction;
import io.github.itech_mm.apiro.service.variables.VariableResolver;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

final class RequestValues {

    private static final String URL = "request.url";
    private static final String BODY = "request.body";

    private final Map<String, ComputedVariable> rows = new LinkedHashMap<>();
    private final Map<String, String> results = new LinkedHashMap<>();
    private final List<String> active = new ArrayList<>();
    private final Set<String> missing = new LinkedHashSet<>();
    private final FunctionRegistry registry = FunctionRegistry.builtIn();
    private final FunctionContext context = FunctionContext.system();
    private final HttpMethod method;
    private final Set<String> fixed;
    private VariableResolver resolver;
    private Supplier<String> urlSource;
    private Supplier<RequestBody> bodySource;
    private String url;
    private RequestBody body;

    RequestValues(HttpMethod method, List<ComputedVariable> computed, Set<String> fixed) {
        this.method = method;
        this.fixed = fixed;
        for (ComputedVariable row : computed) {
            if (!row.enabled() || row.name().isEmpty()) {
                continue;
            }
            if (!VariableResolver.isValidName(row.name()) || row.name().startsWith("request.")) {
                throw new ComputationException("Before send: '" + row.name() + "' is not an allowed variable name");
            }
            if (rows.put(row.name(), row) != null) {
                throw new ComputationException("Before send: '" + row.name() + "' is defined twice");
            }
        }
    }

    void attach(VariableResolver bound, Supplier<String> urlSupplier, Supplier<RequestBody> bodySupplier) {
        resolver = bound;
        urlSource = urlSupplier;
        bodySource = bodySupplier;
    }

    String lookup(String name) {
        if (fixed.contains(name)) {
            return null;
        }
        if (rows.containsKey(name)) {
            return value(name);
        }
        if (resolver.hasStaticValue(name)) {
            return null;
        }
        return switch (name) {
            case "request.method" -> method.name();
            case URL -> url();
            case "request.path" -> path(url());
            case "request.query" -> query(url());
            case BODY -> bodyText();
            default -> null;
        };
    }

    String url() {
        if (url == null) {
            url = guarded(URL, urlSource);
        }
        return url;
    }

    RequestBody body() {
        if (body == null) {
            body = guarded(BODY, bodySource);
        }
        return body;
    }

    Map<String, String> evaluateAll() {
        Map<String, String> ordered = new LinkedHashMap<>();
        for (String name : rows.keySet()) {
            if (!fixed.contains(name)) {
                ordered.put(name, value(name));
            }
        }
        return ordered;
    }

    Set<String> missing() {
        return missing;
    }

    private String bodyText() {
        RequestBody resolved = body();
        if (resolved.type() == BodyType.NONE) {
            return "";
        }
        if (!resolved.type().isText()) {
            throw new ComputationException("request.body is only available for text bodies, not " + resolved.type());
        }
        return resolved.text();
    }

    private String value(String name) {
        String known = results.get(name);
        if (known != null) {
            return known;
        }
        String result = guarded(name, () -> compute(rows.get(name)));
        results.put(name, result);
        return result;
    }

    private String compute(ComputedVariable row) {
        ValueFunction function = registry.find(row.function()).orElseThrow(() -> new ComputationException(
                "Before send '" + row.name() + "': unknown function " + row.function()));
        Map<String, String> given = new LinkedHashMap<>();
        row.inputs().forEach((key, template) -> {
            note(template);
            String resolved = resolver.resolve(template);
            note(resolved);
            given.put(key, resolved);
        });
        try {
            return function.apply(Inputs.of(function.descriptor(), given), context);
        } catch (ComputationException error) {
            throw error;
        } catch (RuntimeException error) {
            throw new ComputationException("Before send '" + row.name() + "': " + error.getMessage());
        }
    }

    private void note(String text) {
        for (VariableResolver.Reference reference : resolver.scan(text)) {
            if (!reference.defined() && !reference.name().startsWith("request.")) {
                missing.add(reference.name());
            }
        }
    }

    private <T> T guarded(String key, Supplier<T> source) {
        int at = active.indexOf(key);
        if (at >= 0) {
            List<String> cycle = new ArrayList<>(active.subList(at, active.size()));
            cycle.add(key);
            throw new ComputationException("Before send: circular reference " + String.join(" -> ", cycle));
        }
        active.add(key);
        try {
            return source.get();
        } finally {
            active.remove(active.size() - 1);
        }
    }

    private static String path(String url) {
        String bare = url.split("[?#]", 2)[0];
        int scheme = bare.indexOf("://");
        if (scheme < 0) {
            return bare;
        }
        int slash = bare.indexOf('/', scheme + 3);
        return slash < 0 ? "/" : bare.substring(slash);
    }

    private static String query(String url) {
        String bare = url.split("#", 2)[0];
        int mark = bare.indexOf('?');
        return mark < 0 ? "" : bare.substring(mark + 1);
    }
}
