package io.github.itech_mm.apiro.ui;

import io.github.itech_framework.core.annotations.components.levels.Service;
import io.github.itech_framework.core.annotations.dependency.Use;
import io.github.itech_framework.java_fx.router.Router;
import java.util.function.Consumer;

@Service
public class Navigation {

    @Use
    private Router router;

    private String current = Pages.WORKSPACE;
    private Consumer<String> host;

    public String current() {
        return current;
    }

    public void registerHost(Consumer<String> host) {
        this.host = host;
    }

    public void unregisterHost(Consumer<String> host) {
        if (this.host == host) {
            this.host = null;
        }
    }

    public void go(String route) {
        if (route == null || route.equals(current)) {
            return;
        }
        current = route;
        if (host != null) {
            host.accept(route);
        } else {
            router.off(route);
        }
    }
}
