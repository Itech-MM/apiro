package io.github.itech_mm.apiro.service.scenario;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

public record SuggestionScope(boolean allFolders, Set<String> folderNames) {

    public SuggestionScope {
        folderNames = folderNames == null ? Set.of() : Set.copyOf(folderNames);
    }

    public static SuggestionScope all() {
        return new SuggestionScope(true, Set.of());
    }

    public static SuggestionScope ofFolders(Collection<String> folderNames) {
        if (folderNames == null || folderNames.isEmpty()) {
            return new SuggestionScope(false, Set.of());
        }
        Set<String> clean = new LinkedHashSet<>();
        for (String name : folderNames) {
            if (name != null && !name.isBlank()) {
                clean.add(name.trim());
            }
        }
        return new SuggestionScope(false, clean);
    }

    public boolean includes(String folderName) {
        if (allFolders) {
            return true;
        }
        String normalized = folderName == null || folderName.isBlank() ? "General" : folderName.trim();
        return folderNames.contains(normalized) || (folderName != null && folderNames.contains(folderName));
    }
}
