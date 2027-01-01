package io.github.itech_mm.apiro.mcp;

import io.github.itech_mm.apiro.mcp.audit.AuditLog;
import io.github.itech_mm.apiro.mcp.license.UsageLedger;
import io.github.itech_mm.apiro.service.http.RequestTransport;
import java.util.concurrent.atomic.AtomicReference;

public final class ExecutionContext {

    private final RequestTransport transport;
    private final ExecutionGuard guard;
    private final AuditLog auditLog;
    private final MockServerManager mockServers;
    private final UsageLedger usageLedger;
    private final AtomicReference<String> clientName = new AtomicReference<>("");
    private final AtomicReference<String> clientVersion = new AtomicReference<>("");

    public ExecutionContext(RequestTransport transport, ExecutionGuard guard, AuditLog auditLog) {
        this(transport, guard, auditLog, new MockServerManager(), UsageLedger.noop());
    }

    public ExecutionContext(
            RequestTransport transport,
            ExecutionGuard guard,
            AuditLog auditLog,
            MockServerManager mockServers) {
        this(transport, guard, auditLog, mockServers, UsageLedger.noop());
    }

    public ExecutionContext(
            RequestTransport transport,
            ExecutionGuard guard,
            AuditLog auditLog,
            MockServerManager mockServers,
            UsageLedger usageLedger) {
        this.transport = transport;
        this.guard = guard == null ? new ExecutionGuard() : guard;
        this.auditLog = auditLog == null ? AuditLog.noop() : auditLog;
        this.mockServers = mockServers == null ? new MockServerManager() : mockServers;
        this.usageLedger = usageLedger == null ? UsageLedger.noop() : usageLedger;
    }

    public static ExecutionContext defaults(AuditLog auditLog) {
        return new ExecutionContext(null, new ExecutionGuard(), auditLog);
    }

    public RequestTransport transport() {
        return transport;
    }

    public ExecutionGuard guard() {
        return guard;
    }

    public AuditLog auditLog() {
        return auditLog;
    }

    public MockServerManager mockServers() {
        return mockServers;
    }

    public UsageLedger usageLedger() {
        return usageLedger;
    }

    public String clientName() {
        return clientName.get();
    }

    public String clientVersion() {
        return clientVersion.get();
    }

    public void setClientInfo(String name, String version) {
        clientName.set(name == null ? "" : name);
        clientVersion.set(version == null ? "" : version);
    }
}
