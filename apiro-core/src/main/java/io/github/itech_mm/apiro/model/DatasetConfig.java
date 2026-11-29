package io.github.itech_mm.apiro.model;

public record DatasetConfig(String filePath, String delimiter, boolean hasHeader,
                            int startRow, int endRow, boolean stopOnFailure) {

    public DatasetConfig {
        filePath = filePath == null ? "" : filePath.trim();
        delimiter = delimiter == null || delimiter.isEmpty() ? "," : delimiter;
        startRow = Math.max(0, startRow);
        endRow = Math.max(0, endRow);
    }

    public static DatasetConfig ofFile(String filePath) {
        return new DatasetConfig(filePath, ",", true, 0, 0, false);
    }

    public boolean isConfigured() {
        return !filePath.isBlank();
    }
}
