package io.github.itech_mm.apiro.mcp;

import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.service.mock.MockHttpServer;
import io.github.itech_mm.apiro.service.mock.MockServerLog;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages loopback-only local MockHttpServer instances scoped to an MCP session.
 */
public final class MockServerManager {

    public record Status(
            boolean running,
            String host,
            int port,
            String baseUrl,
            int ruleCount,
            long hitCount,
            List<MockServerLog> recentLogs) {
        public static Status stopped() {
            return new Status(false, MockHttpServer.DEFAULT_HOST, 0, "", 0, 0L, List.of());
        }
    }

    private final ConcurrentHashMap<String, MockHttpServer> servers = new ConcurrentHashMap<>();

    public synchronized Status start(String projectName, Project project, String environmentId, int port, boolean cors)
            throws IOException {
        String key = normalize(projectName);
        int requestedPort = Math.max(0, port);
        MockHttpServer existing = servers.get(key);
        if (existing != null && existing.isRunning()
                && (requestedPort == 0 || existing.port() == requestedPort)) {
            existing.update(project, environmentId);
            return snapshot(existing, 20);
        }
        if (existing != null) {
            existing.stop();
            servers.remove(key);
        }
        // Strictly bind to loopback only (127.0.0.1).
        MockHttpServer created = new MockHttpServer(MockHttpServer.DEFAULT_HOST, requestedPort, cors);
        created.update(project, environmentId);
        created.start();
        servers.put(key, created);
        return snapshot(created, 20);
    }

    public Status status(String projectName, int logLimit) {
        MockHttpServer server = servers.get(normalize(projectName));
        if (server == null || !server.isRunning()) {
            return Status.stopped();
        }
        return snapshot(server, logLimit);
    }

    public synchronized boolean stop(String projectName) {
        MockHttpServer server = servers.remove(normalize(projectName));
        if (server == null) {
            return false;
        }
        boolean wasRunning = server.isRunning();
        server.stop();
        return wasRunning;
    }

    public synchronized void stopAll() {
        for (MockHttpServer server : servers.values()) {
            try {
                server.stop();
            } catch (RuntimeException ignored) {
            }
        }
        servers.clear();
    }

    private static Status snapshot(MockHttpServer server, int logLimit) {
        List<MockServerLog> all = server.recentLogs();
        int cap = Math.max(1, Math.min(200, logLimit));
        List<MockServerLog> recent = all.size() <= cap ? all : all.subList(all.size() - cap, all.size());
        return new Status(
                server.isRunning(),
                server.host(),
                server.port(),
                server.baseUrl(),
                server.enabledRuleCount(),
                server.hitCount(),
                List.copyOf(recent));
    }

    private static String normalize(String projectName) {
        return projectName == null ? "" : projectName.trim().toLowerCase(Locale.ROOT);
    }
}
