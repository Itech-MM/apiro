package io.github.itech_mm.apiro.cli;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import io.github.itech_framework.core.annotations.components.levels.Presentation;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.repository.ProjectStore;
import io.github.itech_mm.apiro.service.project.ProjectTree;

import java.io.BufferedReader;
import java.io.Console;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

@Presentation
public final class VarCommand implements Command {

    private static final String ENV = "--env";
    private static final String ENV_SHORT = "-e";
    private static final String FOLDER = "--folder";
    private static final String SECRET = "--secret";
    private static final String JSON = "--json";
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_.\\-]+");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private record Scope(String label, String id, List<Variable> variables, Function<List<Variable>, Project> replace) {
    }

    record VariableLine(String scope, String scopeId, String name, String value, boolean secret, boolean enabled,
                        boolean hasValue) {
    }

    @Override
    public String name() {
        return "var";
    }

    @Override
    public String summary() {
        return "List, set and remove variables";
    }

    @Override
    public String usage() {
        return """
                Usage: apiro var list <project> [options]
                       apiro var set <project> <name> [<value>] [options]
                       apiro var remove <project> <name> [options]

                Without a scope option, 'set' and 'remove' work on project variables, and
                'list' shows every variable. When the same name is defined more than once,
                a folder wins over the environment, which wins over the project.

                Leave the value out to type it when asked. A secret is then not shown, and
                does not stay in your command history. Put -- before a value that starts
                with '-'.

                Options:
                  -e, --env <environment>   Work on an environment, by name or id
                  --folder <folder>         Work on a folder, by name, path or id
                  --secret                  With 'set' and -e: keep the value out of the
                                            project file. It is stored on this machine only,
                                            as plain text
                  --json                    With 'list': print JSON
                """;
    }

    @Override
    public Set<String> valueOptions() {
        return Set.of(ENV, ENV_SHORT, FOLDER);
    }

    @Override
    public Set<String> flagOptions() {
        return Set.of(SECRET, JSON);
    }

    @Override
    public int run(Arguments arguments, PrintStream out, PrintStream err) throws IOException {
        List<String> given = arguments.positionals();
        String action = given.isEmpty() ? "" : given.get(0);
        boolean list = action.equals("list") && given.size() == 2;
        boolean set = action.equals("set") && (given.size() == 3 || given.size() == 4);
        boolean remove = action.equals("remove") && given.size() == 3;
        if (!list && !set && !remove) {
            throw new CliException("Expected 'list <project>', 'set <project> <name> [<value>]' or "
                    + "'remove <project> <name>'");
        }
        if (arguments.flag(JSON) && !list) {
            throw new CliException(JSON + " is only used with 'var list'");
        }
        if (arguments.flag(SECRET) && !set) {
            throw new CliException(SECRET + " is only used with 'var set'");
        }
        String environment = arguments.value(ENV) != null ? arguments.value(ENV) : arguments.value(ENV_SHORT);
        String folder = arguments.value(FOLDER);
        if (environment != null && folder != null) {
            throw new CliException("Use " + ENV + " or " + FOLDER + ", not both");
        }
        if (arguments.flag(SECRET) && environment == null) {
            throw new CliException("Only an environment variable can be secret. Add -e <environment>.");
        }
        String file = ProjectFiles.resolve(given.get(1));
        ProjectStore.Opened opened = ProjectFiles.openFile(file);
        Project project = opened.project();
        if (list) {
            list(project, environment, folder, arguments.flag(JSON), out);
            return 0;
        }
        Scope scope = scope(project, environment, folder);
        String name = given.get(2).trim();
        List<Variable> variables = new ArrayList<>(scope.variables());
        Optional<Variable> existing = variables.stream()
                .filter(variable -> variable.key().equals(name))
                .findFirst();
        if (remove) {
            if (existing.isEmpty()) {
                throw new CliException("No variable '" + name + "' in " + scope.label());
            }
            variables.removeIf(variable -> variable.key().equals(name));
            ProjectStore.save(scope.replace().apply(variables), opened.state(), Path.of(file));
            out.println("Removed '" + name + "' from " + scope.label());
            return 0;
        }
        if (!NAME.matcher(name).matches()) {
            throw new CliException("Invalid variable name '" + name + "'. Use letters, digits, '_', '.' or '-'.");
        }
        boolean secret = arguments.flag(SECRET) || existing.map(Variable::secret).orElse(false);
        String value = given.size() == 4 ? given.get(3) : readValue(name, secret);
        Variable changed = new Variable(name, value, true, secret);
        if (existing.isPresent()) {
            int index = variables.indexOf(existing.get());
            variables.removeIf(variable -> variable.key().equals(name));
            variables.add(index, changed);
        } else {
            variables.add(changed);
        }
        ProjectStore.save(scope.replace().apply(variables), opened.state(), Path.of(file));
        out.println("Set '" + name + "' in " + scope.label() + (secret ? " (secret)" : ""));
        if (folder == null) {
            for (ProjectLookup.FolderPath candidate : ProjectLookup.folders(project)) {
                if (candidate.folder().variables().stream()
                        .anyMatch(variable -> variable.enabled() && variable.key().equals(name))) {
                    err.println("apiro: warning: folder '" + candidate.path() + "' also defines '" + name
                            + "' and wins for its requests. Use --folder " + candidate.folder().id()
                            + " to set it there.");
                }
            }
        }
        return 0;
    }

    private static Scope scope(Project project, String environment, String folder) {
        if (environment != null) {
            Environment found = ProjectLookup.environment(project, environment);
            return new Scope("environment '" + found.name() + "'", found.id(), found.variables(), next -> {
                List<Environment> environments = new ArrayList<>(project.environments());
                environments.set(environments.indexOf(found),
                        new Environment(found.id(), found.name(), next));
                return ProjectEdits.withEnvironments(project, environments);
            });
        }
        if (folder != null) {
            ProjectLookup.FolderPath found = ProjectLookup.folder(project, folder);
            return folderScope(project, found);
        }
        return new Scope("project", null, project.variables(),
                next -> ProjectEdits.withVariables(project, next));
    }

    private static Scope folderScope(Project project, ProjectLookup.FolderPath found) {
        Folder folder = found.folder();
        return new Scope("folder '" + found.path() + "'", folder.id(), folder.variables(),
                next -> ProjectTree.withFolder(project, new Folder(folder.id(), folder.name(), folder.auth(),
                        folder.headers(), next, folder.settings(), folder.items())));
    }

    private static void list(Project project, String environment, String folder, boolean json, PrintStream out) {
        List<Scope> scopes = new ArrayList<>();
        if (environment != null || folder != null) {
            scopes.add(scope(project, environment, folder));
        } else {
            scopes.add(scope(project, null, null));
            project.environments().forEach(found -> scopes.add(scope(project, found.id(), null)));
            ProjectLookup.folders(project).forEach(found -> scopes.add(folderScope(project, found)));
        }
        scopes.removeIf(scope -> scope.variables().isEmpty());
        if (json) {
            List<VariableLine> lines = new ArrayList<>();
            for (Scope scope : scopes) {
                for (Variable variable : scope.variables()) {
                    lines.add(new VariableLine(scope.label(), scope.id(), variable.key(),
                            variable.secret() ? null : variable.value(), variable.secret(), variable.enabled(),
                            !variable.value().isEmpty()));
                }
            }
            out.println(GSON.toJson(lines));
            return;
        }
        if (scopes.isEmpty()) {
            out.println("No variables.");
            return;
        }
        for (Scope scope : scopes) {
            out.println(Character.toUpperCase(scope.label().charAt(0)) + scope.label().substring(1));
            for (Variable variable : scope.variables()) {
                String shown = !variable.secret() ? variable.value()
                        : variable.value().isEmpty() ? "(secret, no value)" : "(secret)";
                out.println("  " + variable.key() + " = " + shown + (variable.enabled() ? "" : "  (disabled)"));
            }
        }
    }

    private static String readValue(String name, boolean secret) throws IOException {
        Console console = System.console();
        String value = null;
        if (console == null) {
            value = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).readLine();
        } else if (secret) {
            char[] typed = console.readPassword("%s: ", name);
            value = typed == null ? null : new String(typed);
        } else {
            value = console.readLine("%s: ", name);
        }
        if (value == null) {
            throw new CliException("No value given for '" + name + "'");
        }
        return value;
    }
}
