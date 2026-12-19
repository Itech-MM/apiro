package io.github.itech_mm.apiro.mcp.license;

public interface EntitlementService {

    EntitlementResult check(Feature feature);

    void refresh();
}
