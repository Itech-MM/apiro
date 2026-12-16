package io.github.itech_mm.apiro.ui;

import java.io.InputStream;
import java.net.URL;

import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.application.Preloader;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.paint.ImagePattern;
import javafx.scene.shape.Rectangle;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.util.Duration;

public class ApiroPreloader extends Preloader {

    public static final class StatusNotification implements PreloaderNotification {

        private final double progress;
        private final String message;

        public StatusNotification(double progress, String message) {
            this.progress = Math.max(0.0, Math.min(1.0, progress));
            this.message = message == null ? "" : message;
        }

        public double progress() {
            return progress;
        }

        public String message() {
            return message;
        }
    }

    public static final class ReadyNotification implements PreloaderNotification {
    }

    private static final String[] SPLASH_IMAGE_PATHS = {
        "/static/images/app-splash-screen-v1.png",
        "/images/app-splash-screen-v1.png"
    };
    private static final double WIDTH = 640;
    private static final double HEIGHT = 360;
    private static final double CORNER_ARC = 24;
    private static final double FRAMEWORK_PROGRESS_SHARE = 0.42;
    private static final Duration PROGRESS_ANIM_DURATION = Duration.millis(60);
    private static final Duration FADE_OUT_DURATION = Duration.millis(90);

    private Stage stage;
    private StackPane root;
    private VBox contentBox;
    private Label statusLabel;
    private Label percentLabel;
    private final DoubleProperty progressValue = new SimpleDoubleProperty(0);
    private Timeline progressTimeline;
    private double highestProgress;
    private boolean closing;

    @Override
    public void start(Stage primaryStage) {
        stage = primaryStage;
        stage.initStyle(StageStyle.TRANSPARENT);
        stage.getProperties().put("apiro.theme.skip", Boolean.TRUE);
        stage.getProperties().put("itech.window.frame.attached", Boolean.TRUE);
        stage.setTitle("Apiro");
        loadIcons(stage);

        root = new StackPane();
        root.setPrefSize(WIDTH, HEIGHT);
        root.setMinSize(WIDTH, HEIGHT);
        root.setMaxSize(WIDTH, HEIGHT);
        root.setStyle(
                "-fx-background-color: #181825;"
                        + "-fx-background-radius: 12;");

        StackPane imageLayer = new StackPane();
        imageLayer.setPrefSize(WIDTH, HEIGHT);
        imageLayer.setMinSize(WIDTH, HEIGHT);
        imageLayer.setMaxSize(WIDTH, HEIGHT);
        Rectangle imageClip = new Rectangle(WIDTH, HEIGHT);
        imageClip.setArcWidth(CORNER_ARC);
        imageClip.setArcHeight(CORNER_ARC);

        Rectangle backgroundImage = buildSplashImageShape();
        
        if (backgroundImage != null) {
            imageLayer.getChildren().add(backgroundImage);
        }

        Region fullScreenOverlay = new Region();
        fullScreenOverlay.setPrefSize(WIDTH, HEIGHT);
        fullScreenOverlay.setMinSize(WIDTH, HEIGHT);
        fullScreenOverlay.setMaxSize(WIDTH, HEIGHT);
        fullScreenOverlay.setMouseTransparent(true);
        fullScreenOverlay.setStyle(
                "-fx-background-color: rgba(15, 17, 26, 0.60);"
                        + "-fx-background-radius: 12;");
        imageLayer.getChildren().add(fullScreenOverlay);

        Label titleLabel = new Label("Apiro");
        titleLabel.setStyle(
                "-fx-text-fill: #F8FAFC;"
                        + "-fx-font-size: 18px;"
                        + "-fx-font-weight: bold;");

        Label descriptionLabel = new Label("The API Orchestration Workbench");
        descriptionLabel.setStyle(
                "-fx-text-fill: #CBD5E1;"
                        + "-fx-font-size: 12px;");

        VBox brandBox = new VBox(2, titleLabel, descriptionLabel);

        statusLabel = new Label("Starting Apiro...");
        statusLabel.setStyle(
                "-fx-text-fill: #E2E8F0;"
                        + "-fx-font-size: 11.5px;");
        statusLabel.setMinWidth(0);
        statusLabel.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(statusLabel, Priority.ALWAYS);

        percentLabel = new Label("0%");
        percentLabel.setStyle(
                "-fx-text-fill: #94A3B8;"
                        + "-fx-font-size: 11px;");
        percentLabel.setMinWidth(Region.USE_PREF_SIZE);

        HBox statusRow = new HBox(8, statusLabel, percentLabel);
        statusRow.setAlignment(Pos.CENTER_LEFT);

        StackPane progressTrack = new StackPane();
        progressTrack.setMaxWidth(Double.MAX_VALUE);
        progressTrack.setPrefHeight(4);
        progressTrack.setMinHeight(4);
        progressTrack.setMaxHeight(4);
        progressTrack.setAlignment(Pos.CENTER_LEFT);
        progressTrack.setStyle(
                "-fx-background-color: rgba(255, 255, 255, 0.16);"
                        + "-fx-background-radius: 2;");

        Region progressFill = new Region();
        progressFill.setPrefHeight(4);
        progressFill.setMinHeight(4);
        progressFill.setMaxHeight(4);
        progressFill.setMinWidth(0);
        progressFill.setMaxWidth(Region.USE_PREF_SIZE);
        progressFill.prefWidthProperty().bind(progressTrack.widthProperty().multiply(progressValue));
        progressFill.setStyle(
                "-fx-background-color: #3B82F6;"
                        + "-fx-background-radius: 2;");
        progressTrack.getChildren().add(progressFill);

        VBox progressBox = new VBox(6, statusRow, progressTrack);

        contentBox = new VBox(10, brandBox, progressBox);
        contentBox.setAlignment(Pos.BOTTOM_LEFT);
        contentBox.setMaxWidth(Double.MAX_VALUE);
        contentBox.setMaxHeight(Region.USE_PREF_SIZE);
        StackPane.setAlignment(contentBox, Pos.BOTTOM_CENTER);
        StackPane.setMargin(contentBox, new Insets(0, 36, 32, 36));

        Region borderOverlay = new Region();
        borderOverlay.setPrefSize(WIDTH, HEIGHT);
        borderOverlay.setMinSize(WIDTH, HEIGHT);
        borderOverlay.setMaxSize(WIDTH, HEIGHT);
        borderOverlay.setMouseTransparent(true);
        borderOverlay.setStyle(
                "-fx-background-color: transparent;"
                        + "-fx-border-color: rgba(255, 255, 255, 0.14);"
                        + "-fx-border-width: 1;"
                        + "-fx-border-radius: 12;");

        root.getChildren().addAll(imageLayer, contentBox, borderOverlay);

        Rectangle rootClip = new Rectangle(WIDTH, HEIGHT);
        rootClip.setArcWidth(CORNER_ARC);
        rootClip.setArcHeight(CORNER_ARC);
        root.setClip(rootClip);

        Scene scene = new Scene(root, WIDTH, HEIGHT, Color.TRANSPARENT);
        stage.setScene(scene);
        stage.centerOnScreen();
        stage.setAlwaysOnTop(true);
        stage.show();
    }

    @Override
    public void handleApplicationNotification(PreloaderNotification info) {
        if (statusLabel == null || closing) {
            return;
        }
        if (info instanceof StatusNotification status) {
            updateProgress(status.progress(), status.message());
            return;
        }
        if (info instanceof ReadyNotification) {
            finishAndHide();
            return;
        }
        if (info instanceof ProgressNotification pn) {
            double raw = Math.max(0.0, Math.min(1.0, pn.getProgress()));
            double scaled = raw * FRAMEWORK_PROGRESS_SHARE;
            updateProgress(scaled, frameworkMessage(raw));
        }
    }

    @Override
    public boolean handleErrorNotification(ErrorNotification info) {
        if (stage != null) {
            stage.setAlwaysOnTop(false);
        }
        if (progressTimeline != null) {
            progressTimeline.stop();
        }
        progressValue.set(0);
        if (statusLabel != null) {
            String details = info.getDetails();
            if ((details == null || details.isBlank()) && info.getCause() != null) {
                details = info.getCause().getMessage();
            }
            statusLabel.setText("Startup failed" + (details == null || details.isBlank() ? "" : ": " + details));
            statusLabel.setWrapText(true);
            statusLabel.setStyle("-fx-text-fill: #FCA5A5; -fx-font-size: 11.5px; -fx-font-weight: bold;");
        }
        if (percentLabel != null) {
            percentLabel.setText("");
        }
        if (contentBox != null) {
            Button closeButton = new Button("Close");
            closeButton.setStyle(
                    "-fx-background-color: #EF4444;"
                            + "-fx-text-fill: #FFFFFF;"
                            + "-fx-font-size: 11px;"
                            + "-fx-font-weight: bold;"
                            + "-fx-background-radius: 6;"
                            + "-fx-padding: 5 14 5 14;"
                            + "-fx-cursor: hand;");
            closeButton.setOnAction(event -> Platform.exit());
            contentBox.getChildren().add(closeButton);
        }
        return true;
    }

    @Override
    public void handleStateChangeNotification(StateChangeNotification evt) {
    }

    private void updateProgress(double nextProgress, String message) {
        double clamped = Math.max(highestProgress, Math.min(1.0, nextProgress));
        highestProgress = clamped;
        if (message != null && !message.isBlank()) {
            statusLabel.setText(message);
        }
        percentLabel.setText(Math.round(clamped * 100.0) + "%");
        animateBarTo(clamped, null);
    }

    private void animateBarTo(double target, Runnable onDone) {
        if (progressTimeline != null) {
            progressTimeline.stop();
        }
        double current = progressValue.get();
        if (current < 0) {
            progressValue.set(0);
        }
        if (Math.abs(progressValue.get() - target) < 0.005) {
            progressValue.set(target);
            if (onDone != null) {
                onDone.run();
            }
            return;
        }
        progressTimeline = new Timeline(new KeyFrame(
                PROGRESS_ANIM_DURATION,
                new KeyValue(progressValue, target, Interpolator.EASE_OUT)));
        if (onDone != null) {
            progressTimeline.setOnFinished(event -> onDone.run());
        }
        progressTimeline.play();
    }

    private void finishAndHide() {
        closing = true;
        highestProgress = 1.0;
        if (progressTimeline != null) {
            progressTimeline.stop();
        }
        progressValue.set(1.0);
        if (statusLabel != null) {
            statusLabel.setText("Ready");
        }
        if (percentLabel != null) {
            percentLabel.setText("100%");
        }
        fadeOutAndClose();
    }

    private void fadeOutAndClose() {
        if (stage == null || root == null) {
            return;
        }
        FadeTransition fade = new FadeTransition(FADE_OUT_DURATION, root);
        fade.setFromValue(root.getOpacity());
        fade.setToValue(0.0);
        fade.setOnFinished(event -> {
            stage.setAlwaysOnTop(false);
            stage.hide();
            stage.close();
        });
        fade.play();
    }

    private static String frameworkMessage(double rawProgress) {
        if (rawProgress < 0.3) {
            return "Scanning application components...";
        }
        if (rawProgress < 0.6) {
            return "Injecting services...";
        }
        if (rawProgress < 0.85) {
            return "Wiring UI controllers...";
        }
        return "Configuring application shell...";
    }

    private static Rectangle buildSplashImageShape() {
        Image image = loadSplashImage();
        if (image == null || image.isError() || image.getWidth() <= 0 || image.getHeight() <= 0) {
            return null;
        }
        double scale = Math.max(WIDTH / image.getWidth(), HEIGHT / image.getHeight());
        double drawnWidth = image.getWidth() * scale;
        double drawnHeight = image.getHeight() * scale;
        double offsetX = (WIDTH - drawnWidth) / 2.0;
        double offsetY = (HEIGHT - drawnHeight) / 2.0;

        Rectangle shape = new Rectangle(WIDTH, HEIGHT);
        shape.setArcWidth(CORNER_ARC);
        shape.setArcHeight(CORNER_ARC);
        shape.setFill(new ImagePattern(image, offsetX, offsetY, drawnWidth, drawnHeight, false));
        shape.setMouseTransparent(true);
        return shape;
    }

    private static Image loadSplashImage() {
        for (String path : SPLASH_IMAGE_PATHS) {
            URL url = ApiroPreloader.class.getResource(path);
            if (url != null) {
                Image image = new Image(url.toExternalForm(), false);
                if (!image.isError() && image.getWidth() > 0) {
                    return image;
                }
            }
            try (InputStream stream = ApiroPreloader.class.getResourceAsStream(path)) {
                if (stream != null) {
                    Image image = new Image(stream);
                    if (!image.isError() && image.getWidth() > 0) {
                        return image;
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private static void loadIcons(Stage target) {
        String[] paths = {
            "/static/logo/logo-24.png",
            "/static/logo/logo-32.png",
            "/static/logo/logo-48.png",
            "/static/logo/logo-80.png",
            "/static/logo/logo-128.png"
        };
        for (String path : paths) {
            try (InputStream stream = ApiroPreloader.class.getResourceAsStream(path)) {
                if (stream != null) {
                    target.getIcons().add(new Image(stream));
                }
            } catch (Exception ignored) {
            }
        }
    }
}
