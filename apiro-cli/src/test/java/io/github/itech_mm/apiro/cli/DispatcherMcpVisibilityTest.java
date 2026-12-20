package io.github.itech_mm.apiro.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.mcp.McpServer;
import io.github.itech_mm.apiro.mcp.license.DefaultEntitlementService;
import io.github.itech_mm.apiro.service.workspace.ProjectRegistry;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DispatcherMcpVisibilityTest {

    @TempDir
    Path tempDir;

    @Test
    void hidesMcpFromHelpAndCliWhenNoValidTokenExists() throws Exception {
        Assumptions.assumeTrue(System.getenv("APIRO_LICENSE_TOKEN") == null
                || System.getenv("APIRO_LICENSE_TOKEN").isBlank());
        String previousUserHome = System.getProperty("user.home");
        System.setProperty("user.home", tempDir.toString());
        try {
            Path localToken = ProjectRegistry.standard().home().resolve(DefaultEntitlementService.LOCAL_TOKEN_FILE);
            Assumptions.assumeFalse(Files.isRegularFile(localToken));

            Dispatcher dispatcher = createDispatcher();

            RunResult help = invoke(dispatcher, List.of("--help"));
            assertEquals(0, help.exit());
            assertFalse(help.out().contains("  mcp "));

            RunResult helpMcp = invoke(dispatcher, List.of("help", "mcp"));
            assertEquals(2, helpMcp.exit());
            assertTrue(helpMcp.err().contains("unknown command 'mcp'"));

            RunResult runMcp = invoke(dispatcher, List.of("mcp", "status"));
            assertEquals(2, runMcp.exit());
            assertTrue(runMcp.err().contains("unknown command 'mcp'"));

            RunResult explicitMissing = invoke(dispatcher,
                    List.of("mcp", "status", "--license-file", tempDir.resolve("missing.fxs").toString()));
            assertEquals(McpServer.EXIT_LICENSE_ERROR, explicitMissing.exit());
            assertTrue(explicitMissing.err().contains("license error"));
        } finally {
            if (previousUserHome == null) {
                System.clearProperty("user.home");
            } else {
                System.setProperty("user.home", previousUserHome);
            }
        }
    }

    private static Dispatcher createDispatcher() throws Exception {
        Dispatcher dispatcher = new Dispatcher();
        setField(dispatcher, "listCommand", new ListCommand());
        setField(dispatcher, "showCommand", new ShowCommand());
        setField(dispatcher, "sendCommand", new SendCommand());
        setField(dispatcher, "scenarioCommand", new ScenarioCommand());
        setField(dispatcher, "mockCommand", new MockCommand());
        setField(dispatcher, "importCommand", new ImportCommand());
        setField(dispatcher, "updateCommand", new UpdateCommand());
        setField(dispatcher, "envCommand", new EnvCommand());
        setField(dispatcher, "varCommand", new VarCommand());
        setField(dispatcher, "projectsCommand", new ProjectsCommand());
        setField(dispatcher, "addCommand", new AddCommand());
        setField(dispatcher, "removeCommand", new RemoveCommand());
        setField(dispatcher, "doctorCommand", new DoctorCommand());
        setField(dispatcher, "licenseCommand", new LicenseCommand());
        setField(dispatcher, "mcpCommand", new McpCommand());
        Method collect = Dispatcher.class.getDeclaredMethod("collectCommands");
        collect.setAccessible(true);
        collect.invoke(dispatcher);
        return dispatcher;
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static RunResult invoke(Dispatcher dispatcher, List<String> args) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int exit = dispatcher.dispatch(
                args,
                new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));
        return new RunResult(
                exit,
                out.toString(StandardCharsets.UTF_8),
                err.toString(StandardCharsets.UTF_8));
    }

    private record RunResult(int exit, String out, String err) {
    }
}
