package io.github.itech_mm.apiro.ui;

import io.github.itech_framework.core.annotations.components.levels.Service;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

@Service
public class SidePanelState {

    private final BooleanProperty visible = new SimpleBooleanProperty(true);
    private final StringProperty title = new SimpleStringProperty("Requests");

    public BooleanProperty visibleProperty() {
        return visible;
    }

    public StringProperty titleProperty() {
        return title;
    }
}
