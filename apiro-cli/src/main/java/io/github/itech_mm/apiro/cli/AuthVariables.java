package io.github.itech_mm.apiro.cli;

import io.github.itech_mm.apiro.model.AuthConfig;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestItem;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

final class AuthVariables {

    record Result(Project project, Set<String> names) {
    }

    private AuthVariables() {
    }

    static Result fill(Project project, Set<String> untouched) {
        Set<String> names = new LinkedHashSet<>();
        List<ProjectItem> items = fill(project.items(), untouched, names);
        return new Result(ProjectEdits.withItems(project, items), names);
    }

    private static List<ProjectItem> fill(List<ProjectItem> items, Set<String> untouched, Set<String> names) {
        List<ProjectItem> result = new ArrayList<>();
        for (ProjectItem item : items) {
            if (item instanceof Folder folder) {
                boolean imported = folder.items().stream().anyMatch(AuthVariables::imported);
                AuthConfig auth = imported ? filled(folder.auth(), names) : folder.auth();
                result.add(new Folder(folder.id(), folder.name(), auth, folder.headers(), folder.variables(),
                        folder.settings(), fill(folder.items(), untouched, names)));
            } else if (item instanceof RequestItem request && imported(request)
                    && !untouched.contains(request.id())) {
                result.add(new RequestItem(request.id(), request.name(), request.method(), request.url(),
                        request.query(), request.headers(), filled(request.auth(), names), request.body(),
                        request.settings(), request.manifestEndpointId(), request.imported(),
                        request.computed()));
            } else {
                result.add(item);
            }
        }
        return result;
    }

    private static boolean imported(ProjectItem item) {
        return item instanceof RequestItem request && request.manifestEndpointId() != null;
    }

    private static AuthConfig filled(AuthConfig auth, Set<String> names) {
        if (auth == null) {
            return null;
        }
        return switch (auth.type()) {
            case BEARER -> {
                if (!auth.token().isEmpty()) {
                    yield auth;
                }
                names.add("token");
                yield AuthConfig.bearer("${token}");
            }
            case BASIC -> {
                if (!auth.username().isEmpty() || !auth.password().isEmpty()) {
                    yield auth;
                }
                names.add("username");
                names.add("password");
                yield AuthConfig.basic("${username}", "${password}");
            }
            case API_KEY -> {
                if (!auth.keyName().isEmpty() || !auth.keyValue().isEmpty()) {
                    yield auth;
                }
                names.add("apiKeyName");
                names.add("apiKey");
                yield AuthConfig.apiKey("${apiKeyName}", "${apiKey}");
            }
            case NONE, INHERIT -> auth;
        };
    }
}
