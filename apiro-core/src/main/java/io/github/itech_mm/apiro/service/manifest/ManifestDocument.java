package io.github.itech_mm.apiro.service.manifest;

import io.github.itech_mm.apiro.spec.Manifest;

public record ManifestDocument(Manifest manifest, ManifestExtras extras) {

    public ManifestDocument {
        extras = extras == null ? ManifestExtras.EMPTY : extras;
    }
}
