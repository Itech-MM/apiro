package io.github.itech_mm.apiro.ui.editor;

import io.github.itech_framework.code_editor.CodeEditor;
import io.github.itech_framework.code_editor.formatting.CodeFormatter;
import io.github.itech_framework.code_editor.formatting.FormatOptions;
import io.github.itech_framework.code_editor.internal.BuiltInFormatters;
import io.github.itech_framework.code_editor.language.EditorLanguage;
import io.github.itech_framework.code_editor.language.FormatterSpec;
import io.github.itech_framework.code_editor.language.LanguageRegistry;
import io.github.itech_framework.code_editor.language.template.TemplateLanguages;
import io.github.itech_framework.code_editor.language.template.TemplateLoader;
import io.github.itech_framework.code_editor.theme.ThemeTokens;
import io.github.itech_mm.apiro.service.editor.EditorConfig;
import io.github.itech_mm.apiro.service.editor.EditorConfigStore;
import io.github.itech_mm.apiro.service.format.XmlPretty;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;

public final class EditorConfigManager {

    private static final EditorConfigManager INSTANCE = new EditorConfigManager();

    private final ObjectProperty<EditorConfig> active = new SimpleObjectProperty<>(EditorConfig.defaults());
    private final AtomicInteger revision = new AtomicInteger(1);
    private final Map<String, EditorLanguage> baseLanguages = new LinkedHashMap<>();
    private final List<String> customLanguageErrors = new ArrayList<>();
    private boolean initialized;

    private EditorConfigManager() {
    }

    public static EditorConfigManager get() {
        return INSTANCE;
    }

    public synchronized void initialize() {
        if (initialized) {
            return;
        }
        initialized = true;
        captureBaseLanguages();
        reloadCustomLanguages();
        EditorConfig loaded = EditorConfigStore.load();
        active.set(loaded);
        applyLanguageOverlays(loaded);
    }

    public EditorConfig active() {
        return active.get();
    }

    public ObjectProperty<EditorConfig> configProperty() {
        return active;
    }

    public int revision() {
        return revision.get();
    }

    public synchronized void applyAndSave(EditorConfig config) throws IOException {
        EditorConfig next = config == null ? EditorConfig.defaults() : config;
        String error = EditorConfig.validate(next, ThemeTokens.names());
        if (!error.isEmpty()) {
            throw new IllegalArgumentException(error);
        }
        EditorConfigStore.save(next);
        applyLanguageOverlays(next);
        revision.incrementAndGet();
        active.set(next);
    }

    public synchronized List<String> reloadCustomLanguages() {
        customLanguageErrors.clear();
        Path dir = EditorConfigStore.languagesDirectory();
        if (Files.isDirectory(dir)) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*.json")) {
                for (Path file : stream) {
                    if (!Files.isRegularFile(file)) {
                        continue;
                    }
                    try {
                        EditorLanguage language = TemplateLanguages.fromTemplate(TemplateLoader.load(file));
                        baseLanguages.put(language.getId(), language);
                        LanguageRegistry.getDefault().register(language);
                    } catch (IOException | RuntimeException error) {
                        customLanguageErrors.add(file.getFileName() + ": " + error.getMessage());
                    }
                }
            } catch (IOException error) {
                customLanguageErrors.add("Cannot read " + dir + ": " + error.getMessage());
            }
        }
        applyLanguageOverlays(active.get());
        revision.incrementAndGet();
        return List.copyOf(customLanguageErrors);
    }

    public List<String> customLanguageErrors() {
        return List.copyOf(customLanguageErrors);
    }

    public boolean canFormat(String languageId) {
        String resolved = resolveFormatter(languageId);
        return resolved != null && !"none".equals(resolved);
    }

    public void format(CodeEditor editor, String languageId) {
        if (editor == null) {
            return;
        }
        String resolved = resolveFormatter(languageId);
        if (resolved == null || "none".equals(resolved)) {
            return;
        }
        EditorConfig cfg = active.get();
        int tabSize = cfg.effectiveTabSize(languageId);
        boolean insertSpaces = cfg.effectiveInsertSpaces(languageId);
        if ("xml".equals(resolved)) {
            XmlPretty.format(editor.getText(), tabSize, insertSpaces).ifPresent(editor::setText);
            return;
        }
        EditorLanguage language = editor.getLanguageDefinition();
        CodeFormatter formatter;
        if ("json".equals(resolved)) {
            formatter = BuiltInFormatters.forLanguage(
                    LanguageRegistry.getDefault().find("json").orElse(language));
        } else if ("brace".equals(resolved) && language != null) {
            EditorLanguage braceLang = EditorLanguage.builder(language.getId())
                    .displayName(language.getDisplayName())
                    .extensions(language.getExtensions())
                    .autoClosingPairs(language.getAutoClosingPairs())
                    .lineComment(language.getLineComment().orElse(null))
                    .formatter(new FormatterSpec(FormatterSpec.Type.BRACE, FormatterSpec.DEFAULT_BRACKETS, true, false))
                    .keywords(language.getKeywords())
                    .tokenizer(language.getTokenizer())
                    .build();
            formatter = BuiltInFormatters.forLanguage(braceLang);
        } else {
            formatter = BuiltInFormatters.forLanguage(language);
        }
        if (formatter == null) {
            return;
        }
        editor.applyEdits(formatter.format(editor.getText(), new FormatOptions(tabSize, insertSpaces)));
    }

    public String resolveFormatter(String languageId) {
        EditorConfig cfg = active.get();
        String configured = cfg.effectiveFormatter(languageId);
        if (!"auto".equals(configured)) {
            return configured;
        }
        String id = languageId == null ? "" : languageId.trim().toLowerCase(Locale.ROOT);
        if ("xml".equals(id)) {
            return "xml";
        }
        if ("json".equals(id)) {
            return "json";
        }
        EditorLanguage language = LanguageRegistry.getDefault().find(id).orElse(null);
        if (language != null && language.getFormatterSpec().isPresent()) {
            return language.getFormatterSpec().get().type().name().toLowerCase(Locale.ROOT);
        }
        return "none";
    }

    private void captureBaseLanguages() {
        for (EditorLanguage language : LanguageRegistry.getDefault().all()) {
            baseLanguages.putIfAbsent(language.getId(), language);
        }
    }

    private void applyLanguageOverlays(EditorConfig config) {
        captureBaseLanguages();
        LanguageRegistry registry = LanguageRegistry.getDefault();
        for (Map.Entry<String, EditorLanguage> entry : baseLanguages.entrySet()) {
            String id = entry.getKey();
            EditorLanguage base = entry.getValue();
            List<String> extraKeywords = config.language(id).keywords();
            if (extraKeywords.isEmpty()) {
                registry.register(base);
                continue;
            }
            Set<String> mergedKeywords = new LinkedHashSet<>(base.getKeywords());
            mergedKeywords.addAll(extraKeywords);
            EditorLanguage wrapped = EditorLanguage.builder(base.getId())
                    .displayName(base.getDisplayName())
                    .extensions(base.getExtensions())
                    .autoClosingPairs(base.getAutoClosingPairs())
                    .lineComment(base.getLineComment().orElse(null))
                    .formatter(base.getFormatterSpec().orElse(null))
                    .keywords(mergedKeywords)
                    .tokenizer(new KeywordOverlayTokenizer(base.getTokenizer(), extraKeywords))
                    .build();
            registry.register(wrapped);
        }
    }
}
