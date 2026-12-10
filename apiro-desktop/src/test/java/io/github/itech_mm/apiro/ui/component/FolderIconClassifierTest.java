package io.github.itech_mm.apiro.ui.component;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.ui.component.FolderIconClassifier.Role;
import org.junit.jupiter.api.Test;

class FolderIconClassifierTest {

    @Test
    void detectsSemanticFolderCategoriesAcrossNamingStyles() {
        assertEquals(Role.AUTH, FolderIconClassifier.classify("AuthController"));
        assertEquals(Role.AUTH, FolderIconClassifier.classify("oauth2-tokens"));
        assertEquals(Role.USERS, FolderIconClassifier.classify("user_profiles"));
        assertEquals(Role.USERS, FolderIconClassifier.classify("CustomerAccounts"));
        assertEquals(Role.COMMERCE, FolderIconClassifier.classify("OrderController"));
        assertEquals(Role.COMMERCE, FolderIconClassifier.classify("payment-billing"));
        assertEquals(Role.ADMIN, FolderIconClassifier.classify("AdminManagement"));
        assertEquals(Role.ADMIN, FolderIconClassifier.classify("system_settings"));
        assertEquals(Role.HEALTH, FolderIconClassifier.classify("HealthController"));
        assertEquals(Role.HEALTH, FolderIconClassifier.classify("actuator-metrics"));
        assertEquals(Role.MEDIA, FolderIconClassifier.classify("FileUploadController"));
        assertEquals(Role.MEDIA, FolderIconClassifier.classify("media_assets"));
    }

    @Test
    void avoidsFalseSubstringsAndFallsBackToDefault() {
        assertEquals(Role.COMMERCE, FolderIconClassifier.classify("ProductCatalog"));
        assertEquals(Role.DEFAULT, FolderIconClassifier.classify("General"));
        assertEquals(Role.DEFAULT, FolderIconClassifier.classify("v1"));
        assertEquals(Role.DEFAULT, FolderIconClassifier.classify(""));
        assertEquals(Role.DEFAULT, FolderIconClassifier.classify(null));
        assertFalse(Role.DEFAULT.hasBadge());
        assertFalse(Role.ROOT.hasBadge());
        assertTrue(Role.AUTH.hasBadge());
    }
}
