package io.github.itech_mm.apiro.model;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public record Project(String format, int version, String id, String name, String description,
                      RequestSettings settings, AuthConfig auth, List<KeyValue> headers,
                      List<Variable> variables, List<Environment> environments,
                      List<ProjectItem> items, List<ComputedVariable> computed,
                      List<Prerequisite> prerequisites, List<MockRule> mocks, MockProfile mockProfile) {

    public static final String FORMAT = "apiro-project";
    public static final int BASE_VERSION = 1;
    public static final int SCENARIO_VERSION = 2;
    public static final int HEADERS_VERSION = 3;
    public static final int OVERRIDES_VERSION = 4;
    public static final int MANIFEST_VERSION = 5;
    public static final int BRANCHES_VERSION = 6;
    public static final int STEP_REQUEST_OVERRIDES_VERSION = 7;
    public static final int LOOPS_DATA_VERSION = 8;
    public static final int COMPUTED_VERSION = 9;
    public static final int CAPTURES_VERSION = 10;
    public static final int PREREQUISITES_VERSION = 11;
    public static final int STEP_AUTH_VERSION = 12;
    public static final int MOCKS_VERSION = 13;
    public static final int ENVIRONMENT_ACCESS_VERSION = 14;
    public static final int END_STEP_VERSION = 15;
    public static final int CURRENT_VERSION = END_STEP_VERSION;

    public Project {
        format = format == null || format.isBlank() ? FORMAT : format;
        version = version <= 0 ? CURRENT_VERSION : version;
        id = id == null || id.isBlank() ? UUID.randomUUID().toString() : id;
        name = name == null ? "" : name;
        description = description == null ? "" : description;
        settings = settings == null ? RequestSettings.defaults() : settings;
        auth = auth == null || auth.isInherit() ? AuthConfig.none() : auth;
        headers = headers == null ? List.of() : List.copyOf(headers);
        variables = variables == null ? List.of() : List.copyOf(variables);
        environments = environments == null ? List.of() : List.copyOf(environments);
        items = items == null ? List.of() : List.copyOf(items);
        computed = computed == null ? List.of() : List.copyOf(computed);
        prerequisites = prerequisites == null ? List.of() : List.copyOf(prerequisites);
        mocks = mocks == null ? List.of() : List.copyOf(mocks);
        mockProfile = mockProfile == null ? MockProfile.defaults() : mockProfile;
    }

    public Project(String format, int version, String id, String name, String description,
                   RequestSettings settings, AuthConfig auth, List<KeyValue> headers,
                   List<Variable> variables, List<Environment> environments, List<ProjectItem> items,
                   List<ComputedVariable> computed, List<Prerequisite> prerequisites, List<MockRule> mocks) {
        this(format, version, id, name, description, settings, auth, headers, variables, environments, items,
                computed, prerequisites, mocks, null);
    }

    public Project(String format, int version, String id, String name, String description,
                   RequestSettings settings, AuthConfig auth, List<KeyValue> headers,
                   List<Variable> variables, List<Environment> environments, List<ProjectItem> items,
                   List<ComputedVariable> computed, List<Prerequisite> prerequisites) {
        this(format, version, id, name, description, settings, auth, headers, variables, environments, items,
                computed, prerequisites, null, null);
    }

    public Project(String format, int version, String id, String name, String description,
                   RequestSettings settings, AuthConfig auth, List<KeyValue> headers,
                   List<Variable> variables, List<Environment> environments, List<ProjectItem> items,
                   List<ComputedVariable> computed) {
        this(format, version, id, name, description, settings, auth, headers, variables, environments, items,
                computed, null);
    }

    public Project(String format, int version, String id, String name, String description,
                   RequestSettings settings, AuthConfig auth, List<KeyValue> headers,
                   List<Variable> variables, List<Environment> environments, List<ProjectItem> items) {
        this(format, version, id, name, description, settings, auth, headers, variables, environments, items, null);
    }

    public static Project create(String name) {
        return new Project(null, 0, null, name, null, null, null, null, null, null, null);
    }

    public Project withItems(List<ProjectItem> next) {
        return new Project(format, version, id, name, description, settings, auth, headers, variables,
                environments, next, computed, prerequisites, mocks, mockProfile);
    }

    public Project withVariables(List<Variable> next) {
        return new Project(format, version, id, name, description, settings, auth, headers, next,
                environments, items, computed, prerequisites, mocks, mockProfile);
    }

    public Project withEnvironments(List<Environment> next) {
        return new Project(format, version, id, name, description, settings, auth, headers, variables,
                next, items, computed, prerequisites, mocks, mockProfile);
    }

    public Project withComputed(List<ComputedVariable> next) {
        return new Project(format, version, id, name, description, settings, auth, headers, variables,
                environments, items, next, prerequisites, mocks, mockProfile);
    }

    public Project withPrerequisites(List<Prerequisite> next) {
        return new Project(format, version, id, name, description, settings, auth, headers, variables,
                environments, items, computed, next, mocks, mockProfile);
    }

    public Project withMocks(List<MockRule> next) {
        return new Project(format, version, id, name, description, settings, auth, headers, variables,
                environments, items, computed, prerequisites, next, mockProfile);
    }

    public Project withMockProfile(MockProfile next) {
        return new Project(format, version, id, name, description, settings, auth, headers, variables,
                environments, items, computed, prerequisites, mocks, next);
    }

    public Optional<Environment> findEnvironment(String environmentId) {
        return environments.stream()
                .filter(e -> e.id().equals(environmentId))
                .findFirst();
    }

    public Optional<ProjectItem> findItem(String itemId) {
        return Folder.of("", items).find(itemId);
    }
}
