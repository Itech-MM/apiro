package io.github.itech_mm.apiro.ui.editor;

import io.github.itech_framework.code_editor.CodeEditor;
import io.github.itech_mm.apiro.service.variables.VariableResolver;
import java.lang.ref.WeakReference;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;

public final class VariableStyler {

    public static final String STYLE = "var-ref";
    public static final String MISSING_STYLE = "var-missing";

    private static final List<WeakReference<Runnable>> REFRESHERS = new CopyOnWriteArrayList<>();

    private VariableStyler() {
    }

    public static void install(CodeEditor editor) {
        install(editor, null);
    }

    public static void install(CodeEditor editor, Runnable onScopeOrTextRefresh) {
        boolean[] applying = {false};
        Runnable apply = () -> {
            if (applying[0]) {
                return;
            }
            applying[0] = true;
            try {
                int length = editor.getLength();
                if (length > 0) {
                    editor.removeStyleClass(0, length, STYLE);
                    editor.removeStyleClass(0, length, MISSING_STYLE);
                }
                String text = editor.getText();
                if (text != null && text.indexOf("${") >= 0) {
                    Matcher matcher = VariableResolver.REFERENCE.matcher(text);
                    while (matcher.find()) {
                        String name = matcher.group(1);
                        String style = VariablePreview.isDefined(name) ? STYLE : MISSING_STYLE;
                        editor.addStyleClass(matcher.start(), matcher.end(), style);
                    }
                }
                if (onScopeOrTextRefresh != null) {
                    onScopeOrTextRefresh.run();
                }
            } finally {
                applying[0] = false;
            }
        };
        editor.textProperty().addListener((obs, old, now) -> apply.run());
        editor.addHighlightListener(apply);
        editor.getProperties().put("apiro.variable.styler.refresher", apply);
        REFRESHERS.add(new WeakReference<>(apply));
    }

    public static void refreshAll() {
        Iterator<WeakReference<Runnable>> it = REFRESHERS.iterator();
        List<WeakReference<Runnable>> dead = new java.util.ArrayList<>();
        while (it.hasNext()) {
            WeakReference<Runnable> ref = it.next();
            Runnable callback = ref.get();
            if (callback == null) {
                dead.add(ref);
            } else {
                callback.run();
            }
        }
        if (!dead.isEmpty()) {
            REFRESHERS.removeAll(dead);
        }
    }
}
