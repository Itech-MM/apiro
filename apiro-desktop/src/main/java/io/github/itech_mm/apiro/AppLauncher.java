package io.github.itech_mm.apiro;

import io.github.itech_mm.apiro.service.logging.LoggingBootstrap;

public class AppLauncher {

    public static void main(String[] args) throws Exception {
        LoggingBootstrap.initialize();
        ApiroMain.main(args);
    }
}
