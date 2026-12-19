package io.github.itech_mm.apiro.cli;

import io.github.itech_framework.core.annotations.components.levels.Presentation;
import io.github.itech_mm.apiro.service.workspace.ProjectRegistry;
import java.io.IOException;
import java.io.PrintStream;
import java.util.Set;

@Presentation
public final class RemoveCommand implements Command {

    @Override
    public String name() {
        return "remove";
    }

    @Override
    public String summary() {
        return "Remove a project name, keeping its file";
    }

    @Override
    public String usage() {
        return """
                Usage: apiro remove <name>

                Removes a name from the list shown by 'apiro projects'.
                The project file is not deleted.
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
        if (arguments.positionals().size() != 1) {
            throw new CliException("Expected a project name");
        }
        ProjectRegistry.Entry removed = ProjectRegistry.standard().remove(arguments.positionals().get(0));
        out.println("Removed '" + removed.name() + "'. The project file was not deleted: " + removed.file());
        return 0;
    }
}
