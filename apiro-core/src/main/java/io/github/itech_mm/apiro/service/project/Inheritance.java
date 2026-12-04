package io.github.itech_mm.apiro.service.project;

import io.github.itech_mm.apiro.model.AuthConfig;
import io.github.itech_mm.apiro.model.ComputedVariable;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.RequestSettings;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

public final class Inheritance {

    public record Effective(AuthConfig auth, RequestSettings settings, List<KeyValue> headers) {
    }

    public enum Scope {
        PROJECT, FOLDER, REQUEST
    }

    public record ComputedLayer(Scope scope, String ownerName, List<ComputedVariable> rows) {
    }

    public record Origin(Scope scope, String ownerName) {
    }

    public record InheritedRow(Origin origin, ComputedVariable row, Origin overriddenBy) {

        public boolean overridden() {
            return overriddenBy != null;
        }
    }

    private Inheritance() {
    }

    public static Optional<Effective> forItem(Project project, String itemId) {
        return forItem(project, itemId, null);
    }

    public static Optional<Effective> forItem(Project project, String itemId, RequestSettings defaultSettings) {
        return path(project.items(), itemId).map(chain -> build(project, chain, defaultSettings));
    }

    public static List<ComputedLayer> computedLayers(Project project, String itemId) {
        List<ComputedLayer> layers = new ArrayList<>();
        addLayer(layers, Scope.PROJECT, project.name(), project.computed());
        if (itemId != null) {
            path(project.items(), itemId).ifPresent(chain -> {
                for (ProjectItem item : chain) {
                    if (item instanceof Folder folder) {
                        addLayer(layers, Scope.FOLDER, folder.name(), folder.computed());
                    } else if (item instanceof RequestItem request) {
                        addLayer(layers, Scope.REQUEST, request.name(), request.computed());
                    }
                }
            });
        }
        return List.copyOf(layers);
    }

    public static List<InheritedRow> inheritedRows(Project project, String itemId, List<ComputedVariable> requestRows) {
        List<ComputedLayer> outer = computedLayers(project, itemId).stream()
                .filter(layer -> layer.scope() != Scope.REQUEST)
                .toList();
        Origin requestOrigin = new Origin(Scope.REQUEST, requestName(project, itemId));
        List<InheritedRow> inherited = new ArrayList<>();
        for (int index = 0; index < outer.size(); index++) {
            ComputedLayer layer = outer.get(index);
            Origin origin = new Origin(layer.scope(), layer.ownerName());
            List<ComputedLayer> inner = outer.subList(index + 1, outer.size());
            for (ComputedVariable row : layer.rows()) {
                Origin overriddenBy = isActive(row) ? overrider(row.name(), inner, requestRows, requestOrigin) : null;
                inherited.add(new InheritedRow(origin, row, overriddenBy));
            }
        }
        return List.copyOf(inherited);
    }

    private static Origin overrider(String name, List<ComputedLayer> inner, List<ComputedVariable> requestRows,
                                    Origin requestOrigin) {
        if (requestRows != null && defines(requestRows, name)) {
            return requestOrigin;
        }
        for (int index = inner.size() - 1; index >= 0; index--) {
            ComputedLayer layer = inner.get(index);
            if (defines(layer.rows(), name)) {
                return new Origin(layer.scope(), layer.ownerName());
            }
        }
        return null;
    }

    private static boolean defines(List<ComputedVariable> rows, String name) {
        return rows.stream().anyMatch(row -> isActive(row) && row.name().equals(name));
    }

    private static boolean isActive(ComputedVariable row) {
        return row.enabled() && !row.name().isEmpty();
    }

    private static String requestName(Project project, String itemId) {
        if (itemId == null) {
            return "";
        }
        return path(project.items(), itemId)
                .map(chain -> chain.get(chain.size() - 1))
                .filter(RequestItem.class::isInstance)
                .map(item -> ((RequestItem) item).name())
                .orElse("");
    }

    private static void addLayer(List<ComputedLayer> layers, Scope scope, String ownerName,
                                 List<ComputedVariable> rows) {
        if (!rows.isEmpty()) {
            layers.add(new ComputedLayer(scope, ownerName, rows));
        }
    }

    private static Effective build(Project project, List<ProjectItem> chain, RequestSettings defaultSettings) {
        AuthConfig auth = project.auth();
        RequestSettings settings = project.settings();
        Map<String, KeyValue> headers = new LinkedHashMap<>();
        applyHeaders(headers, project.headers());
        for (ProjectItem item : chain) {
            AuthConfig itemAuth = authOf(item);
            if (itemAuth != null && !itemAuth.isInherit()) {
                auth = itemAuth;
            }
            settings = merge(settings, settingsOf(item));
            applyHeaders(headers, headersOf(item));
        }
        RequestSettings fallback = defaultSettings == null
                ? RequestSettings.defaults().withDefaults()
                : defaultSettings.withDefaults();
        return new Effective(auth, settings.withDefaults(fallback.connectTimeoutMillis(), fallback.socketTimeoutMillis()),
                List.copyOf(headers.values()));
    }

    private static void applyHeaders(Map<String, KeyValue> target, List<KeyValue> layer) {
        for (KeyValue header : layer) {
            String key = header.key().trim().toLowerCase(Locale.ROOT);
            if (key.isEmpty()) {
                continue;
            }
            if (header.enabled()) {
                target.put(key, header);
            } else {
                target.remove(key);
            }
        }
    }

    private static RequestSettings merge(RequestSettings parent, RequestSettings child) {
        if (child == null) {
            return parent;
        }
        return new RequestSettings(
                pick(child.connectTimeoutMillis(), parent.connectTimeoutMillis()),
                pick(child.socketTimeoutMillis(), parent.socketTimeoutMillis()),
                pick(child.followRedirects(), parent.followRedirects()),
                pick(child.maxRedirects(), parent.maxRedirects()),
                pick(child.proxyHost(), parent.proxyHost()),
                pick(child.proxyPort(), parent.proxyPort()));
    }

    private static <T> T pick(T child, T parent) {
        return child != null ? child : parent;
    }

    private static AuthConfig authOf(ProjectItem item) {
        return item instanceof Folder folder ? folder.auth() : ((RequestItem) item).auth();
    }

    private static RequestSettings settingsOf(ProjectItem item) {
        return item instanceof Folder folder ? folder.settings() : ((RequestItem) item).settings();
    }

    private static List<KeyValue> headersOf(ProjectItem item) {
        return item instanceof Folder folder ? folder.headers() : ((RequestItem) item).headers();
    }

    private static Optional<List<ProjectItem>> path(List<ProjectItem> items, String id) {
        for (ProjectItem item : items) {
            if (item.id().equals(id)) {
                List<ProjectItem> found = new ArrayList<>();
                found.add(item);
                return Optional.of(found);
            }
            if (item instanceof Folder folder) {
                Optional<List<ProjectItem>> inner = path(folder.items(), id);
                if (inner.isPresent()) {
                    inner.get().add(0, folder);
                    return inner;
                }
            }
        }
        return Optional.empty();
    }
}