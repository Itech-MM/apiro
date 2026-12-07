package io.github.itech_mm.apiro.cli;

import io.github.itech_mm.apiro.service.manifest.ManifestDocument;
import io.github.itech_mm.apiro.service.manifest.ManifestFetcher;
import io.github.itech_mm.apiro.service.manifest.ManifestReader;
import io.github.itech_mm.apiro.spec.Manifest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Locale;

record ManifestSource(String location, boolean remote) {

    static ManifestSource of(String text) {
        String value = text.trim();
        String lower = value.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            return new ManifestSource(value, true);
        }
        try {
            Path file = Path.of(value);
            if (Files.isRegularFile(file)) {
                return new ManifestSource(file.toAbsolutePath().normalize().toString(), false);
            }
        } catch (InvalidPathException error) {
            throw missing(value);
        }
        throw missing(value);
    }

    Manifest load(String token) throws IOException {
        return loadDocument(token).manifest();
    }

    ManifestDocument loadDocument(String token) throws IOException {
        if (remote) {
            return ManifestFetcher.fetchDocument(location, token);
        }
        if (token != null) {
            throw new CliException("--token is only used with an http or https address");
        }
        try {
            return ManifestReader.readDocument(Path.of(location));
        } catch (IOException error) {
            throw new IOException("Cannot read " + location + ": " + error.getMessage(), error);
        }
    }

    String origin() {
        return remote ? ManifestFetcher.origin(location) : "";
    }

    private static CliException missing(String value) {
        return new CliException("Manifest file not found: " + value
                + ". An application address must start with http:// or https://");
    }
}
