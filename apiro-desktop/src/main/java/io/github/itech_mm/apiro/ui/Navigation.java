package io.github.itech_mm.apiro.ui;

import io.github.itech_framework.core.annotations.components.levels.Service;
import io.github.itech_framework.core.annotations.dependency.Use;
import io.github.itech_framework.java_fx.router.Router;

@Service
public class Navigation {

    @Use
    private Router router;

    private String current = Pages.WORKSPACE;

    public String current() {
        return current;
    }

    public void go(String route) {
        if (route == null || route.equals(current)) {
            return;
        }
        current = route;
        router.off(route);
    }
}
