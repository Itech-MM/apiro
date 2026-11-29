package io.github.itech_mm.apiro.cli;

import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.Variable;

import java.util.List;

final class ProjectEdits {

    private ProjectEdits() {
    }

    static Project withVariables(Project project, List<Variable> variables) {
        return copy(project, variables, project.environments(), project.items());
    }

    static Project withEnvironments(Project project, List<Environment> environments) {
        return copy(project, project.variables(), environments, project.items());
    }

    static Project withItems(Project project, List<ProjectItem> items) {
        return copy(project, project.variables(), project.environments(), items);
    }

    private static Project copy(Project project, List<Variable> variables, List<Environment> environments,
                                List<ProjectItem> items) {
        return new Project(project.format(), project.version(), project.id(), project.name(), project.description(),
                project.settings(), project.auth(), project.headers(), variables, environments, items);
    }
}
