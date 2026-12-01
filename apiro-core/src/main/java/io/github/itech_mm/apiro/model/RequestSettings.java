package io.github.itech_mm.apiro.model;

public record RequestSettings(Integer connectTimeoutMillis, Integer socketTimeoutMillis, Boolean followRedirects,
                              Integer maxRedirects, String proxyHost, Integer proxyPort) {

    public static RequestSettings defaults() {
        return new RequestSettings(null, null, null, null, null, null);
    }

    public RequestSettings withDefaults() {
        return withDefaults(10000, 30000);
    }

    public RequestSettings withDefaults(int defaultConnectTimeoutMillis, int defaultSocketTimeoutMillis) {
        return new RequestSettings(
                connectTimeoutMillis == null ? defaultConnectTimeoutMillis : connectTimeoutMillis,
                socketTimeoutMillis == null ? defaultSocketTimeoutMillis : socketTimeoutMillis,
                followRedirects == null ? Boolean.TRUE : followRedirects,
                maxRedirects == null ? 5 : maxRedirects,
                proxyHost == null ? "" : proxyHost,
                proxyPort);
    }
}
