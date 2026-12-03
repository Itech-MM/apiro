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
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

final class RequestValues {

    private static final String URL = "request.url";
    private static final String BODY = "request.body";

    private record Frame(String key, String label, String name, int index) {
    }

    private final Map<String, List<ComputedVariable>> chains = new LinkedHashMap<>();
    private final Map<String, String> results = new LinkedHashMap<>();
    private final Deque<Frame> frames = new ArrayDeque<>();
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

    RequestValues(HttpMethod method, List<List<ComputedVariable>> layers, Set<String> fixed) {
        this.method = method;
        this.fixed = fixed;
        for (List<ComputedVariable> layer : layers) {
            Set<String> seen = new LinkedHashSet<>();
            for (ComputedVariable row : layer) {
                if (!row.enabled() || row.name().isEmpty()) {
                    continue;
                }
                if (!VariableResolver.isValidName(row.name()) || row.name().startsWith("request.")) {
                    throw new ComputationException(
                            "Before send: '" + row.name() + "' is not an allowed variable name");
                }
                if (!seen.add(row.name())) {
                    throw new ComputationException("Before send: '" + row.name() + "' is defined twice");
                }
                chains.computeIfAbsent(row.name(), key -> new ArrayList<>()).add(row);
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
        List<ComputedVariable> chain = chains.get(name);
        if (chain != null) {
            return chainValue(name, chain.size());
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
            url = guarded(new Frame(URL, URL, null, -1), urlSource);
        }
        return url;
    }

    RequestBody body() {
        if (body == null) {
            body = guarded(new Frame(BODY, BODY, null, -1), bodySource);
        }
        return body;
    }

    Map<String, String> evaluateAll() {
        Map<String, String> ordered = new LinkedHashMap<>();
        for (Map.Entry<String, List<ComputedVariable>> entry : chains.entrySet()) {
            if (!fixed.contains(entry.getKey())) {
                ordered.put(entry.getKey(), value(entry.getKey(), entry.getValue().size() - 1));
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

    private String chainValue(String name, int size) {
        Frame current = frames.peek();
        if (current == null || !name.equals(current.name())) {
            return value(name, size - 1);
        }
        if (current.index() > 0) {
            return value(name, current.index() - 1);
        }
        if (resolver.hasStaticValue(name)) {
            return null;
        }
        throw circular(List.of(current.label(), name));
    }

    private String value(String name, int index) {
        String key = name + "#" + index;
        String known = results.get(key);
        if (known != null) {
            return known;
        }
        String result = guarded(new Frame(key, name, name, index), () -> compute(chains.get(name).get(index)));
        results.put(key, result);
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

    private <T> T guarded(Frame frame, Supplier<T> source) {
        List<Frame> path = new ArrayList<>(frames);
        Collections.reverse(path);
        for (int at = 0; at < path.size(); at++) {
            if (path.get(at).key().equals(frame.key())) {
                List<String> cycle = new ArrayList<>(path.subList(at, path.size()).stream().map(Frame::label).toList());
                cycle.add(frame.label());
                throw circular(cycle);
            }
        }
        frames.push(frame);
        try {
            return source.get();
        } finally {
            frames.pop();
        }
    }

    private static ComputationException circular(List<String> cycle) {
        return new ComputationException("Before send: circular reference " + String.join(" -> ", cycle));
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
