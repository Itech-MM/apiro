package io.github.itech_mm.apiro.mcp;

@FunctionalInterface
public interface ProgressListener {

    ProgressListener NONE = (progress, total, message) -> {
    };

    void onProgress(double progress, Double total, String message);
}
