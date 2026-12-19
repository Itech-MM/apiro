package io.github.itech_mm.apiro.ui.settings;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import io.github.itech_mm.apiro.repository.AtomicFiles;
import io.github.itech_mm.apiro.service.workspace.ProjectRegistry;
import io.github.itech_mm.apiro.ui.AppStatus;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * Desktop "MCP access" settings page: license presence, client config copy,
 * local mcp-policy.json editor, and recent mcp-audit.jsonl viewer/clear.
 */
final class McpAccessPage {

    private static final String POLICY_FILE = "mcp-policy.json";
    private static final String AUDIT_FILE = "mcp-audit.jsonl";
    private static final String LICENSE_FILE = "license.token";
    private static final String ENV_LICENSE = "APIRO_LICENSE_TOKEN";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final Path home;
    private final AppStatus status;
    private final SettingsPage page;
    private final TextField projectField = new TextField("shop");
    private final ComboBox<String> profileBox = new ComboBox<>(
            FXCollections.observableArrayList("explore", "test", "build", "full"));
    private final ComboBox<String> clientBox = new ComboBox<>(
            FXCollections.observableArrayList("claude-desktop", "claude-code", "cursor", "vscode", "generic"));
    private final TextArea snippetArea = new TextArea();
    private final TextArea policyArea = new TextArea();
    private final Label policyStatus = new Label();
    private final VBox auditList = new VBox(4);

    McpAccessPage(AppStatus status) {
        this.status = status;
        this.home = ProjectRegistry.standard().home();

        VBox content = new VBox(14);
        content.getChildren().addAll(
                licenseSection(),
                clientConfigSection(),
                policySection(),
                auditSection());

        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("settings-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        VBox root = new VBox(scroll);
        VBox.setVgrow(root, Priority.ALWAYS);
        this.page = new SettingsPage("MCP access", root);

        profileBox.setValue("test");
        clientBox.setValue("claude-desktop");
        refreshSnippet();
        loadPolicy();
        refreshAudit();
    }

    SettingsPage page() {
        return page;
    }

    private VBox licenseSection() {
        Label heading = sectionTitle("License status");
        String envToken = System.getenv(ENV_LICENSE);
        Path localToken = home.resolve(LICENSE_FILE);
        String summary;
        if (envToken != null && !envToken.isBlank()) {
            summary = "Token detected in environment variable " + ENV_LICENSE + " (value hidden).";
        } else if (Files.isRegularFile(localToken)) {
            summary = "Token file present at " + localToken + " (value hidden).";
        } else {
            summary = "No license token configured. Set " + ENV_LICENSE + " or place a token file at " + localToken + ".";
        }
        Label info = new Label(summary);
        info.setWrapText(true);
        info.getStyleClass().add("settings-page-hint");
        return new VBox(4, heading, info);
    }

    private VBox clientConfigSection() {
        Label heading = sectionTitle("Client configuration");
        projectField.setPromptText("Project name");
        projectField.textProperty().addListener((obs, old, next) -> refreshSnippet());
        profileBox.valueProperty().addListener((obs, old, next) -> refreshSnippet());
        clientBox.valueProperty().addListener((obs, old, next) -> refreshSnippet());

        Button copy = new Button("Copy");
        copy.getStyleClass().add("settings-browse-button");
        copy.setOnAction(event -> {
            ClipboardContent clip = new ClipboardContent();
            clip.putString(snippetArea.getText());
            Clipboard.getSystemClipboard().setContent(clip);
            if (status != null) {
                status.show("Copied MCP client configuration.");
            }
        });

        HBox controls = new HBox(8, new Label("Project"), projectField,
                new Label("Profile"), profileBox,
                new Label("Client"), clientBox, copy);
        controls.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(projectField, Priority.ALWAYS);

        snippetArea.setEditable(false);
        snippetArea.setPrefRowCount(7);
        snippetArea.setStyle("-fx-font-family: monospace; -fx-font-size: 11px;");
        return new VBox(6, heading, controls, snippetArea);
    }

    private VBox policySection() {
        Label heading = sectionTitle("Local policy (" + home.resolve(POLICY_FILE) + ")");
        Label hint = new Label("Local settings can tighten project environment access, configure suppressBodies, and set execution limits.");
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-page-hint");

        policyArea.setPrefRowCount(8);
        policyArea.setStyle("-fx-font-family: monospace; -fx-font-size: 11px;");

        Button save = new Button("Save policy");
        save.getStyleClass().add("settings-browse-button");
        save.setOnAction(event -> savePolicy());

        Button reload = new Button("Reload");
        reload.getStyleClass().add("link-button");
        reload.setOnAction(event -> loadPolicy());

        policyStatus.getStyleClass().add("settings-page-hint");
        HBox bar = new HBox(8, save, reload, policyStatus);
        bar.setAlignment(Pos.CENTER_LEFT);
        return new VBox(6, heading, hint, policyArea, bar);
    }

    private VBox auditSection() {
        Label heading = sectionTitle("Recent MCP activity");
        Button refresh = new Button("Refresh");
        refresh.getStyleClass().add("link-button");
        refresh.setOnAction(event -> refreshAudit());

        Button clear = new Button("Clear MCP log");
        clear.getStyleClass().addAll("plugin-action-button", "plugin-danger-button");
        clear.setOnAction(event -> {
            try {
                Files.deleteIfExists(home.resolve(AUDIT_FILE));
                refreshAudit();
                if (status != null) {
                    status.show("Cleared MCP audit log.");
                }
            } catch (IOException error) {
                if (status != null) {
                    status.show("Could not clear MCP log: " + error.getMessage());
                }
            }
        });

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox header = new HBox(8, heading, spacer, refresh, clear);
        header.setAlignment(Pos.CENTER_LEFT);
        return new VBox(6, header, auditList);
    }

    private void refreshSnippet() {
        String project = projectField.getText() == null ? "" : projectField.getText().trim();
        String profile = profileBox.getValue() == null ? "test" : profileBox.getValue();
        String client = clientBox.getValue() == null ? "generic" : clientBox.getValue();
        List<String> args = new ArrayList<>();
        args.add("mcp");
        args.add("serve");
        if (!project.isEmpty()) {
            args.add("--project");
            args.add(project);
        }
        args.add("--profile");
        args.add(profile);

        if ("claude-code".equals(client)) {
            snippetArea.setText("claude mcp add apiro -e APIRO_LICENSE_TOKEN=<your-token> -- apiro "
                    + String.join(" ", args));
            return;
        }
        Map<String, Object> server = new LinkedHashMap<>();
        if ("vscode".equals(client)) {
            server.put("type", "stdio");
        }
        server.put("command", "apiro");
        server.put("args", args);
        server.put("env", Map.of("APIRO_LICENSE_TOKEN", "<your-token>"));
        String rootKey = "vscode".equals(client) ? "servers" : "mcpServers";
        snippetArea.setText(GSON.toJson(Map.of(rootKey, Map.of("apiro", server))));
    }

    private void loadPolicy() {
        Path file = home.resolve(POLICY_FILE);
        if (!Files.isRegularFile(file)) {
            policyArea.setText("{\n  \"projects\": {},\n  \"limits\": {\n"
                    + "    \"timeoutSeconds\": 120,\n"
                    + "    \"maxConcurrentRuns\": 2,\n"
                    + "    \"outputBytes\": 65536,\n"
                    + "    \"maxSendsPerSession\": 500\n  }\n}");
            policyStatus.setText("Using built-in defaults (file not created yet).");
            return;
        }
        try {
            policyArea.setText(Files.readString(file, StandardCharsets.UTF_8));
            policyStatus.setText("Loaded.");
        } catch (IOException error) {
            policyStatus.setText("Error reading file: " + error.getMessage());
        }
    }

    private void savePolicy() {
        String text = policyArea.getText() == null ? "" : policyArea.getText().trim();
        try {
            JsonParser.parseString(text).getAsJsonObject();
        } catch (JsonParseException | IllegalStateException error) {
            policyStatus.setText("Invalid JSON: " + error.getMessage());
            return;
        }
        try {
            AtomicFiles.write(home.resolve(POLICY_FILE), text + "\n");
            policyStatus.setText("Saved.");
            if (status != null) {
                status.show("Saved MCP policy file.");
            }
        } catch (IOException error) {
            policyStatus.setText("Save failed: " + error.getMessage());
        }
    }

    private void refreshAudit() {
        auditList.getChildren().clear();
        Path file = home.resolve(AUDIT_FILE);
        if (!Files.isRegularFile(file)) {
            Label empty = new Label("No MCP calls recorded yet.");
            empty.getStyleClass().add("settings-page-hint");
            auditList.getChildren().add(empty);
            return;
        }
        try {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            int shown = 0;
            for (int i = lines.size() - 1; i >= 0 && shown < 15; i--) {
                String trimmed = lines.get(i).trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                try {
                    JsonObject obj = JsonParser.parseString(trimmed).getAsJsonObject();
                    String tool = str(obj, "tool");
                    String proj = str(obj, "project");
                    String env = str(obj, "environment");
                    String decision = str(obj, "decision");
                    String outcome = str(obj, "outcome");
                    String time = str(obj, "timestamp");
                    Label row = new Label(time + "  ·  " + tool
                            + (proj.isEmpty() ? "" : "  [" + proj + (env.isEmpty() ? "" : "/" + env) + "]")
                            + "  —  " + decision + " / " + outcome);
                    row.setStyle("-fx-font-family: monospace; -fx-font-size: 11px;");
                    auditList.getChildren().add(row);
                    shown++;
                } catch (JsonParseException | IllegalStateException ignored) {
                }
            }
            if (shown == 0) {
                Label empty = new Label("No MCP calls recorded yet.");
                empty.getStyleClass().add("settings-page-hint");
                auditList.getChildren().add(empty);
            }
        } catch (IOException error) {
            Label err = new Label("Could not read MCP audit log: " + error.getMessage());
            err.getStyleClass().add("settings-error");
            auditList.getChildren().add(err);
        }
    }

    private static Label sectionTitle(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("settings-field-label");
        return label;
    }

    private static String str(JsonObject obj, String key) {
        return obj.has(key) && obj.get(key).isJsonPrimitive() ? obj.get(key).getAsString() : "";
    }
}
