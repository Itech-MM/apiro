package io.github.itech_mm.apiro.ui.page.environments;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import io.github.itech_framework.core.annotations.components.levels.Service;
import io.github.itech_mm.apiro.model.Environment;

@Service
public class EnvironmentsDraft {

    private final Map<String, List<Environment>> drafts = new HashMap<>();

    public void keep(String projectId, List<Environment> next) {
        drafts.put(projectId, List.copyOf(next));
    }

    public Optional<List<Environment>> take(String projectId) {
        return Optional.ofNullable(drafts.remove(projectId));
    }

    public void clear(String projectId) {
        drafts.remove(projectId);
    }
}
