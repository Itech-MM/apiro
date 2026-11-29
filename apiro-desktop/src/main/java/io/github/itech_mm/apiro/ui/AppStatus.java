package io.github.itech_mm.apiro.ui;

import io.github.itech_framework.core.annotations.components.levels.Service;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;

@Service
public class AppStatus {

    private final ReadOnlyStringWrapper message = new ReadOnlyStringWrapper("Ready");

    public ReadOnlyStringProperty messageProperty() {
        return message.getReadOnlyProperty();
    }

    public void show(String text) {
        message.set(text == null ? "" : text);
    }
}
