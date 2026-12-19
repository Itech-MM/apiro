package io.github.itech_mm.apiro.mcp;

import java.io.InputStream;
import java.io.PrintStream;

public interface McpHost {

    void serve(InputStream in, PrintStream out, PrintStream err);
}
