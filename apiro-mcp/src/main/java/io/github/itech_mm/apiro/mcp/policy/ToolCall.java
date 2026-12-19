package io.github.itech_mm.apiro.mcp.policy;

import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.model.HttpMethod;
import java.util.Map;

public record ToolCall(String tool, Level level, String project, String environment,
                       HttpMethod method, String host, Map<String, String> variables) {

    public ToolCall {
        variables = variables == null ? Map.of() : Map.copyOf(variables);
    }
}
