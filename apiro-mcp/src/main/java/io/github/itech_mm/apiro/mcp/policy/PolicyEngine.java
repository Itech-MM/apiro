package io.github.itech_mm.apiro.mcp.policy;

public interface PolicyEngine {

    Decision check(ToolCall call, PolicyContext context);
}
