package io.github.itech_mm.apiro.ui.component;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class FolderIconClassifier {

    public enum Role {
        ROOT("folder-role-root", null),
        DEFAULT("folder-role-default", null),
        AUTH("folder-role-auth", "icon-folder-badge-lock"),
        USERS("folder-role-users", "icon-folder-badge-user"),
        COMMERCE("folder-role-commerce", "icon-folder-badge-cart"),
        ADMIN("folder-role-admin", "icon-folder-badge-gear"),
        HEALTH("folder-role-health", "icon-folder-badge-pulse"),
        MEDIA("folder-role-media", "icon-folder-badge-file");

        private final String colorClass;
        private final String badgeIconClass;

        Role(String colorClass, String badgeIconClass) {
            this.colorClass = colorClass;
            this.badgeIconClass = badgeIconClass;
        }

        public String colorClass() {
            return colorClass;
        }

        public String badgeIconClass() {
            return badgeIconClass;
        }

        public boolean hasBadge() {
            return badgeIconClass != null;
        }
    }

    private static final int MAX_CACHE_SIZE = 512;

    private static final Map<String, Role> CACHE = new ConcurrentHashMap<>();

    private static final Set<String> AUTH_TOKENS = Set.of(
            "auth", "authentication", "authorization", "login", "logout", "signin", "signon", "signup",
            "register", "oauth", "oauth2", "jwt", "token", "tokens", "security", "session", "sessions",
            "iam", "credential", "credentials", "password", "passwords", "sso", "permission", "permissions",
            "role", "roles");

    private static final Set<String> ADMIN_TOKENS = Set.of(
            "admin", "admins", "administrator", "system", "config", "configs", "configuration", "setting",
            "settings", "management", "manage", "internal", "ops", "audit", "superuser");

    private static final Set<String> HEALTH_TOKENS = Set.of(
            "health", "actuator", "metric", "metrics", "status", "ping", "monitor", "monitoring",
            "telemetry", "trace", "traces", "log", "logs", "doc", "docs", "swagger", "openapi",
            "webhook", "webhooks", "heartbeat");

    private static final Set<String> COMMERCE_TOKENS = Set.of(
            "order", "orders", "cart", "carts", "checkout", "payment", "payments", "pay", "billing",
            "invoice", "invoices", "subscription", "subscriptions", "product", "products", "catalog",
            "inventory", "shipping", "refund", "refunds", "transaction", "transactions", "store", "shop",
            "price", "pricing");

    private static final Set<String> USERS_TOKENS = Set.of(
            "user", "users", "account", "accounts", "profile", "profiles", "member", "members",
            "customer", "customers", "client", "clients", "person", "people", "tenant", "tenants",
            "team", "teams", "org", "organization", "organizations");

    private static final Set<String> MEDIA_TOKENS = Set.of(
            "file", "files", "upload", "uploads", "download", "downloads", "media", "storage", "bucket",
            "asset", "assets", "image", "images", "avatar", "avatars", "document", "documents",
            "attachment", "attachments", "export", "exports", "import", "imports", "report", "reports");

    private FolderIconClassifier() {
    }

    public static Role classify(String folderName) {
        if (folderName == null || folderName.isBlank()) {
            return Role.DEFAULT;
        }
        Role cached = CACHE.get(folderName);
        if (cached != null) {
            return cached;
        }
        Role resolved = detect(folderName);
        if (CACHE.size() >= MAX_CACHE_SIZE) {
            CACHE.clear();
        }
        CACHE.putIfAbsent(folderName, resolved);
        return resolved;
    }

    private static Role detect(String name) {
        int len = name.length();
        boolean sawAuth = false;
        boolean sawAdmin = false;
        boolean sawHealth = false;
        boolean sawCommerce = false;
        boolean sawUsers = false;
        boolean sawMedia = false;

        int i = 0;
        StringBuilder token = new StringBuilder(24);
        while (i < len) {
            char ch = name.charAt(i);
            if (!Character.isLetterOrDigit(ch)) {
                if (!token.isEmpty()) {
                    String word = token.toString();
                    sawAuth |= AUTH_TOKENS.contains(word);
                    sawAdmin |= ADMIN_TOKENS.contains(word);
                    sawHealth |= HEALTH_TOKENS.contains(word);
                    sawCommerce |= COMMERCE_TOKENS.contains(word);
                    sawUsers |= USERS_TOKENS.contains(word);
                    sawMedia |= MEDIA_TOKENS.contains(word);
                    token.setLength(0);
                }
                i++;
                continue;
            }
            if (!token.isEmpty() && Character.isUpperCase(ch)) {
                char prev = name.charAt(i - 1);
                boolean splitCamel = Character.isLowerCase(prev) || Character.isDigit(prev)
                        || (Character.isUpperCase(prev) && i + 1 < len && Character.isLowerCase(name.charAt(i + 1)));
                if (splitCamel) {
                    String word = token.toString();
                    sawAuth |= AUTH_TOKENS.contains(word);
                    sawAdmin |= ADMIN_TOKENS.contains(word);
                    sawHealth |= HEALTH_TOKENS.contains(word);
                    sawCommerce |= COMMERCE_TOKENS.contains(word);
                    sawUsers |= USERS_TOKENS.contains(word);
                    sawMedia |= MEDIA_TOKENS.contains(word);
                    token.setLength(0);
                }
            }
            token.append(Character.toLowerCase(ch));
            i++;
        }
        if (!token.isEmpty()) {
            String word = token.toString();
            sawAuth |= AUTH_TOKENS.contains(word);
            sawAdmin |= ADMIN_TOKENS.contains(word);
            sawHealth |= HEALTH_TOKENS.contains(word);
            sawCommerce |= COMMERCE_TOKENS.contains(word);
            sawUsers |= USERS_TOKENS.contains(word);
            sawMedia |= MEDIA_TOKENS.contains(word);
        }

        if (sawAuth) {
            return Role.AUTH;
        }
        if (sawAdmin) {
            return Role.ADMIN;
        }
        if (sawHealth) {
            return Role.HEALTH;
        }
        if (sawCommerce) {
            return Role.COMMERCE;
        }
        if (sawUsers) {
            return Role.USERS;
        }
        if (sawMedia) {
            return Role.MEDIA;
        }
        return Role.DEFAULT;
    }
}
