package io.github.itech_mm.apiro.ui.editor;

import io.github.itech_framework.code_editor.diagnostics.Diagnostic;
import io.github.itech_framework.code_editor.diagnostics.DiagnosticSeverity;
import io.github.itech_framework.code_editor.diagnostics.DiagnosticsProvider;
import io.github.itech_mm.apiro.service.format.BodyValidator;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

public final class BodyDiagnosticsProvider implements DiagnosticsProvider {

    private final Supplier<String> languageSupplier;
    private final VariableDiagnosticsProvider variableDiagnostics;

    public BodyDiagnosticsProvider(Supplier<String> languageSupplier) {
        this(languageSupplier, new VariableDiagnosticsProvider());
    }

    public BodyDiagnosticsProvider(Supplier<String> languageSupplier,
                                   VariableDiagnosticsProvider variableDiagnostics) {
        this.languageSupplier = Objects.requireNonNull(languageSupplier);
        this.variableDiagnostics = Objects.requireNonNull(variableDiagnostics);
    }

    @Override
    public List<Diagnostic> diagnose(String text) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        List<BodyValidator.Issue> syntaxIssues = BodyValidator.validate(languageSupplier.get(), text);
        List<Diagnostic> variableIssues = variableDiagnostics.diagnose(text);
        if (syntaxIssues.isEmpty()) {
            return variableIssues;
        }
        List<Diagnostic> combined = new ArrayList<>(syntaxIssues.size() + variableIssues.size());
        for (BodyValidator.Issue issue : syntaxIssues) {
            combined.add(new Diagnostic(issue.start(), issue.end(), DiagnosticSeverity.ERROR, issue.message()));
        }
        combined.addAll(variableIssues);
        return combined;
    }
}
