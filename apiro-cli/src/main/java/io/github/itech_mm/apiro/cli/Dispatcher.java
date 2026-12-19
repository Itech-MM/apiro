package io.github.itech_mm.apiro.cli;

import io.github.itech_framework.core.annotations.components.levels.Presentation;
import io.github.itech_framework.core.annotations.dependency.Use;
import io.github.itech_framework.core.annotations.methods.OnInit;
import io.github.itech_mm.apiro.service.workspace.WorkspaceException;
import java.io.PrintStream;
import java.util.List;

@Presentation
public class Dispatcher {

    @Use
    private ListCommand listCommand;

    @Use
    private ShowCommand showCommand;

    @Use
    private SendCommand sendCommand;

    @Use
    private ScenarioCommand scenarioCommand;
    @Use
    private MockCommand mockCommand;

    @Use
    private ImportCommand importCommand;

    @Use
    private UpdateCommand updateCommand;

    @Use
    private ProjectsCommand projectsCommand;

    @Use
    private EnvCommand envCommand;

    @Use
    private VarCommand varCommand;

    @Use
    private AddCommand addCommand;

    @Use
    private RemoveCommand removeCommand;

    @Use
    private DoctorCommand doctorCommand;

    @Use
    private McpCommand mcpCommand;

    private List<Command> commands = List.of();

    @OnInit
    private void collectCommands() {
        commands = List.of(listCommand, showCommand, sendCommand, scenarioCommand, mockCommand, importCommand, updateCommand,
                envCommand, varCommand, projectsCommand, addCommand, removeCommand, doctorCommand, mcpCommand);
    }

    int dispatch(List<String> raw, PrintStream out, PrintStream err) {
        List<String> withoutGlobals = Banner.withoutGlobalFlags(raw);
        if (!isMcpServe(withoutGlobals)) {
            Banner.printIfWanted(raw, err);
        }
        raw = withoutGlobals;
        if (raw.isEmpty()) {
            err.print(Usage.general(commands));
            return 2;
        }
        String first = raw.get(0);
        if (isHelp(first) || first.equals("help")) {
            return help(raw, out, err);
        }
        Command command = find(first);
        if (command == null) {
            err.println("apiro: unknown command '" + first + "'");
            err.print(Usage.general(commands));
            return 2;
        }
        List<String> rest = raw.subList(1, raw.size());
        if (wantsHelp(rest)) {
            out.print(command.usage());
            return 0;
        }
        try {
            Arguments arguments = Arguments.parse(rest, command.valueOptions(), command.flagOptions());
            return command.run(arguments, out, err);
        } catch (CliException | WorkspaceException error) {
            err.println("apiro: " + error.getMessage());
            err.println("Run 'apiro help " + command.name() + "' for usage.");
            return 2;
        } catch (Exception error) {
            err.println("apiro: " + describe(error));
            return 1;
        }
    }

    static String describe(Exception error) {
        String message = error.getMessage();
        return message == null || message.isBlank() ? error.getClass().getSimpleName() : message;
    }

    private int help(List<String> raw, PrintStream out, PrintStream err) {
        if (raw.size() < 2 || isHelp(raw.get(1))) {
            out.print(Usage.general(commands));
            return 0;
        }
        Command command = find(raw.get(1));
        if (command == null) {
            err.println("apiro: unknown command '" + raw.get(1) + "'");
            return 2;
        }
        out.print(command.usage());
        return 0;
    }

    private Command find(String name) {
        for (Command command : commands) {
            if (command.name().equals(name)) {
                return command;
            }
        }
        return null;
    }

    private static boolean wantsHelp(List<String> tokens) {
        for (String token : tokens) {
            if (token.equals("--")) {
                return false;
            }
            if (isHelp(token)) {
                return true;
            }
        }
        return false;
    }

    static boolean isMcpServe(List<String> arguments) {
        return arguments.size() >= 2 && arguments.get(0).equals("mcp") && arguments.get(1).equals("serve");
    }

    private static boolean isHelp(String token) {
        return token.equals("-h") || token.equals("--help");
    }
}
