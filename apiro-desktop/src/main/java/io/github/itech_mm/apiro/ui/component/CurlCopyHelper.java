package io.github.itech_mm.apiro.ui.component;

import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.RequestSettings;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.http.CurlCodec;
import io.github.itech_mm.apiro.service.http.RequestPreparer;
import io.github.itech_mm.apiro.service.http.RequestPreparer.PreparedRequest;
import java.util.ArrayList;
import java.util.List;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;

public final class CurlCopyHelper {

    private CurlCopyHelper() {
    }

    public static void copyToClipboard(Project project, String environmentId, List<Variable> captured,
                                       String requestId, RequestSettings defaultSettings) {
        if (project == null || requestId == null || requestId.isBlank()) {
            return;
        }
        String envId = environmentId == null ? "" : environmentId;
        PreparedRequest prepared = RequestPreparer.prepareWithCaptured(project, envId, requestId,
                List.of(), List.of(), captured == null ? List.of() : captured,
                List.of(), null, List.of(), "", defaultSettings);
        List<String> secrets = collectSecretValues(project, envId);
        String command = CurlCodec.format(prepared, true, secrets);
        putClipboard(command);
    }

    public static void copyRawToClipboard(RequestItem fallback) {
        if (fallback == null) {
            return;
        }
        PreparedRequest prepared = new PreparedRequest(
                fallback.method(),
                fallback.url(),
                fallback.headers(),
                fallback.body(),
                RequestSettings.defaults(),
                List.of());
        putClipboard(CurlCodec.format(prepared, true, List.of()));
    }

    private static void putClipboard(String text) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text == null ? "" : text);
        Clipboard.getSystemClipboard().setContent(content);
    }

    private static List<String> collectSecretValues(Project project, String environmentId) {
        List<String> secrets = new ArrayList<>();
        addSecrets(project.variables(), secrets);
        if (environmentId != null && !environmentId.isBlank()) {
            project.findEnvironment(environmentId).ifPresent(env -> addSecrets(env.variables(), secrets));
        }
        addFolderSecrets(project.items(), secrets);
        return secrets;
    }

    private static void addFolderSecrets(List<ProjectItem> items, List<String> secrets) {
        for (ProjectItem item : items) {
            if (item instanceof Folder folder) {
                addSecrets(folder.variables(), secrets);
                addFolderSecrets(folder.items(), secrets);
            }
        }
    }

    private static void addSecrets(List<Variable> variables, List<String> secrets) {
        for (Variable variable : variables) {
            if (variable.enabled() && variable.secret() && !variable.value().isEmpty()) {
                secrets.add(variable.value());
            }
        }
    }
}
