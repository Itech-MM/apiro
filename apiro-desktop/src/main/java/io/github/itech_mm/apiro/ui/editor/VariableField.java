package io.github.itech_mm.apiro.ui.editor;

import io.github.itech_framework.code_editor.CodeEditor;
import io.github.itech_mm.apiro.ui.EditorStyle;
import io.github.itech_mm.apiro.ui.MonoFont;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.ListChangeListener;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.layout.Region;
import javafx.scene.shape.Rectangle;

public class VariableField extends CodeEditor {

    private static final double KV_FONT_SIZE = 12;

    private static final double KV_HEIGHT = 30;

    private static final double CLIP_ARC = 10;

    private static final VariableCompletionProvider COMPLETION = new VariableCompletionProvider();

    private static final VariableDiagnosticsProvider DIAGNOSTICS = new VariableDiagnosticsProvider();

    private final StringProperty value = new SimpleStringProperty("");

    private EventHandler<ActionEvent> onAction;

    private boolean syncing;

    private boolean adjustingFont;

    public VariableField() {
        setSingleLine(true);
        setShowLineNumbers(false);
        EditorStyle.follow(this, "light-plus");
        setFontSize(MonoFont.EDITOR_SIZE);
        setCompletionProvider(COMPLETION);
        setCompletionAutoOpen(true);
        setCompletionMinChars(1);
        setDiagnosticsProvider(DIAGNOSTICS);
        getStyleClass().add("variable-field");
        getStyleClass().addListener((ListChangeListener<String>) change -> {
            syncFieldMode();
            installViewportClip();
        });
        fontFamilyProperty().addListener((obs, old, now) -> syncKvHeight());
        fontSizeProperty().addListener((obs, old, now) -> syncKvHeight());
        singleLineProperty().addListener((obs, old, now) -> syncKvHeight());
        skinProperty().addListener((obs, old, skin) -> {
            if (skin != null) {
                Platform.runLater(this::installViewportClip);
            }
        });
        syncFieldMode();
        textProperty().addListener((obs, old, now) -> {
            if (!syncing) {
                syncing = true;
                value.set(now);
                syncing = false;
            }
        });
        value.addListener((obs, old, now) -> {
            String next = now == null ? "" : now;
            if (!syncing && !next.equals(getText())) {
                syncing = true;
                setText(next);
                syncing = false;
            }
        });
        addEventHandler(ActionEvent.ACTION, event -> {
            if (onAction != null) {
                onAction.handle(event);
            }
        });
        VariableStyler.install(this);
    }

    private boolean isKvField() {
        return getStyleClass().contains("kv-field");
    }

    private void syncFieldMode() {
        if (isKvField()) {
            if (!adjustingFont && getFontSize() != KV_FONT_SIZE) {
                adjustingFont = true;
                try {
                    setFontSize(KV_FONT_SIZE);
                } finally {
                    adjustingFont = false;
                }
            }
            syncKvHeight();
        }
    }

    private void syncKvHeight() {
        if (isKvField() && isSingleLine()) {
            setMinHeight(KV_HEIGHT);
            setPrefHeight(KV_HEIGHT);
            setMaxHeight(KV_HEIGHT);
        }
    }

    private void installViewportClip() {
        Node viewport = lookup(".virtualized-scroll-pane");
        if (!(viewport instanceof Region region)) {
            return;
        }
        if (getStyleClass().contains("url-field")) {
            region.setClip(null);
            return;
        }
        if (region.getClip() instanceof Rectangle existing) {
            existing.setArcWidth(CLIP_ARC);
            existing.setArcHeight(CLIP_ARC);
            return;
        }
        Rectangle clip = new Rectangle();
        clip.setArcWidth(CLIP_ARC);
        clip.setArcHeight(CLIP_ARC);
        clip.widthProperty().bind(region.widthProperty());
        clip.heightProperty().bind(region.heightProperty());
        region.setClip(clip);
    }

    public StringProperty valueProperty() {
        return value;
    }

    public void setOnAction(EventHandler<ActionEvent> handler) {
        this.onAction = handler;
    }

    public void clear() {
        setText("");
    }
}