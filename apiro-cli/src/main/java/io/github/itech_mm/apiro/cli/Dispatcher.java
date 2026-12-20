package io.github.itech_mm.apiro.cli;

import io.github.itech_framework.core.annotations.components.levels.Presentation;
import io.github.itech_framework.core.annotations.dependency.Use;
import io.github.itech_framework.core.annotations.methods.OnInit;
import io.github.itech_mm.apiro.mcp.McpServer;
import io.github.itech_mm.apiro.mcp.license.DefaultEntitlementService;
import io.github.itech_mm.apiro.mcp.license.EntitlementResult;
import io.github.itech_mm.apiro.mcp.license.Feature;
import io.github.itech_mm.apiro.mcp.license.LocalLicenseManager;
import io.github.itech_mm.apiro.service.workspace.ProjectRegistry;
import io.github.itech_mm.apiro.service.workspace.WorkspaceException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.ArrayList;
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
    private LicenseCommand licenseCommand;

    @Use
    private McpCommand mcpCommand;

    private List<Command> commands = List.of();

    @OnInit
    private void collectCommands() {
        commands = List.of(listCommand, showCommand, sendCommand, scenarioCommand, mockCommand, importCommand, updateCommand,
                envCommand, varCommand, projectsCommand, addCommand, removeCommand, doctorCommand, licenseCommand,
                mcpCommand);
    }

    int dispatch(List<String> raw, PrintStream out, PrintStream err) {
        List<String> withoutGlobals = Banner.withoutGlobalFlags(raw);
        if (!isMcpServe(withoutGlobals)) {
            Banner.printIfWanted(raw, err);
        }
        raw = withoutGlobals;
        if (raw.isEmpty()) {
            err.print(Usage.general(visibleCommands()));
            return 2;
        }
        String first = raw.get(0);
        if (isHelp(first) || first.equals("help")) {
            return help(raw, out, err);
        }
        List<String> rest = raw.subList(1, raw.size());
        if (first.equals("mcp")) {
            int gate = checkMcpAccess(rest, err);
            if (gate != 0) {
                return gate;
            }
        }
        Command command = find(first);
        if (command == null) {
            err.println("apiro: unknown command '" + first + "'");
            err.print(Usage.general(visibleCommands()));
            return 2;
        }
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
        List<Command> visible = visibleCommands();
        if (raw.size() < 2 || isHelp(raw.get(1))) {
            out.print(Usage.general(visible));
            return 0;
        }
        Command command = findIn(visible, raw.get(1));
        if (command == null) {
            err.println("apiro: unknown command '" + raw.get(1) + "'");
            return 2;
        }
        out.print(command.usage());
        return 0;
    }

    private int checkMcpAccess(List<String> rest, PrintStream err) {
        if (checkMcpLicense(null).allowed()) {
            return 0;
        }
        Path explicitLicenseFile = extractLicenseFile(rest);
        if (explicitLicenseFile == null) {
            err.println("apiro: unknown command 'mcp'");
            err.print(Usage.general(visibleCommands()));
            return 2;
        }
        EntitlementResult explicit = checkMcpLicense(explicitLicenseFile);
        if (explicit.allowed()) {
            return 0;
        }
        err.println("apiro: license error: " + LocalLicenseManager.friendlyMessage(explicit));
        return McpServer.EXIT_LICENSE_ERROR;
    }

    private List<Command> visibleCommands() {
        if (checkMcpLicense(null).allowed()) {
            return commands;
        }
        List<Command> filtered = new ArrayList<>();
        for (Command command : commands) {
            if (!command.name().equals("mcp")) {
                filtered.add(command);
            }
        }
        return filtered;
    }

    private EntitlementResult checkMcpLicense(Path licenseFile) {
        return DefaultEntitlementService
                .standard(ProjectRegistry.standard().home(), licenseFile)
                .check(Feature.MCP_SERVER);
    }

    private static Path extractLicenseFile(List<String> tokens) {
        for (int i = 0; i < tokens.size(); i++) {
            String token = tokens.get(i);
            if (token.equals("--")) {
                break;
            }
            if (token.equals("--license-file") && i + 1 < tokens.size()) {
                String value = tokens.get(i + 1).trim();
                return value.isEmpty() ? null : Path.of(value);
            }
            if (token.startsWith("--license-file=")) {
                String value = token.substring("--license-file=".length()).trim();
                return value.isEmpty() ? null : Path.of(value);
            }
        }
        return null;
    }

    private Command find(String name) {
        return findIn(commands, name);
    }

    private static Command findIn(List<Command> pool, String name) {
        for (Command command : pool) {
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
