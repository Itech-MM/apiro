package io.github.itech_mm.apiro.ui;

import java.util.HashSet;
import java.util.Set;

import io.github.itech_framework.core.annotations.components.levels.Service;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;

@Service
public class WorkspaceViewState {

    private final Set<String> expandedNodes = new HashSet<>();

    private final BooleanProperty treeVisible = new SimpleBooleanProperty(true);

    private double sideDivider = -1;

    private Runnable draftFlush = () -> {
    };

    public BooleanProperty treeVisibleProperty() {
        return treeVisible;
    }

    public Set<String> expandedNodes() {
        return expandedNodes;
    }

    public void setExpanded(String id, boolean expanded) {
        if (id == null) {
            return;
        }
        if (expanded) {
            expandedNodes.add(id);
        } else {
            expandedNodes.remove(id);
        }
    }

    public double sideDivider() {
        return sideDivider;
    }

    public void setSideDivider(double position) {
        sideDivider = position;
    }

    public void registerDraftFlush(Runnable next) {
        draftFlush = next == null ? () -> {
        } : next;
    }

    public void unregisterDraftFlush(Runnable current) {
        if (draftFlush == current) {
            draftFlush = () -> {
            };
        }
    }

    public void flushDrafts() {
        draftFlush.run();
    }
}
