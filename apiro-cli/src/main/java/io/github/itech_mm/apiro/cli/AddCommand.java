package io.github.itech_mm.apiro.cli;

import io.github.itech_framework.core.annotations.components.levels.Presentation;
import io.github.itech_mm.apiro.service.workspace.ProjectFiles;
import io.github.itech_mm.apiro.service.workspace.ProjectRegistry;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.Set;

@Presentation
public final class AddCommand implements Command {

    @Override
    public String name() {
        return "add";
    }

    @Override
    public String summary() {
        return "Register a project file under a name";
    }

    @Override
    public String usage() {
        return """
                Usage: apiro add <name> <project-file>

                Registers an existing project file, so other commands can use its name.
                The file stays where it is and is not copied.

                A name has up to 64 letters, digits, '-' or '_', starts with a letter or digit,
                and is used once. Upper and lower case are treated as the same.
                """;
    }

    @Override
    public Set<String> valueOptions() {
        return Set.of();
    }

    @Override
    public Set<String> flagOptions() {
        return Set.of();
    }

    @Override
    public int run(Arguments arguments, PrintStream out, PrintStream err) throws IOException {
        if (arguments.positionals().size() != 2) {
            throw new CliException("Expected a name and a project file");
        }
        String name = arguments.positionals().get(0);
        String reference = arguments.positionals().get(1);
        ProjectFiles.openFile(reference);
        String file = Path.of(reference).toAbsolutePath().normalize().toString();
        ProjectRegistry.standard().add(new ProjectRegistry.Entry(name, file, null));
        out.println("Added '" + name + "': " + file);
        return 0;
    }
}
