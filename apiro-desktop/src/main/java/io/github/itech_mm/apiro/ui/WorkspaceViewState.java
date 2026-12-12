package io.github.itech_mm.apiro.ui;

import java.util.HashSet;
import java.util.Set;

import io.github.itech_framework.core.annotations.components.levels.Service;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

@Service
public class WorkspaceViewState {

    private final Set<String> expandedNodes = new HashSet<>();
    private final BooleanProperty treeVisible = new SimpleBooleanProperty(true);
    private final StringProperty revealItemId = new SimpleStringProperty("");
    private double sideDivider = -1;
    private double editorDividerVertical = 0.55;
    private double editorDividerHorizontal = 0.50;
    private Runnable draftFlush = () -> {
    };

    public BooleanProperty treeVisibleProperty() {
        return treeVisible;
    }

    public StringProperty revealItemIdProperty() {
        return revealItemId;
    }

    public void requestReveal(String id) {
        String next = id == null ? "" : id;
        revealItemId.set("");
        revealItemId.set(next);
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

    public double editorDivider(boolean horizontal) {
        return horizontal ? editorDividerHorizontal : editorDividerVertical;
    }

    public void setEditorDivider(boolean horizontal, double position) {
        if (position <= 0.1 || position >= 0.9) {
            return;
        }
        if (horizontal) {
            editorDividerHorizontal = position;
        } else {
            editorDividerVertical = position;
        }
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
