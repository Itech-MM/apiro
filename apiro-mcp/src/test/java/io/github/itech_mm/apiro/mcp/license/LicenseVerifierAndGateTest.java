package io.github.itech_mm.apiro.mcp.license;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.ExecutionContext;
import io.github.itech_mm.apiro.mcp.ExecutionGuard;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpServer;
import io.github.itech_mm.apiro.mcp.McpServerConfig;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.Profile;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolRegistry;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.mcp.audit.AuditLog;
import io.github.itech_mm.apiro.mcp.policy.DefaultPolicyEngine;
import io.github.itech_mm.apiro.mcp.policy.PolicyContext;
import io.github.itech_mm.apiro.mcp.tools.LicenseStatusTool;
import io.github.itech_mm.apiro.service.workspace.ProjectWorkspace;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LicenseVerifierAndGateTest {

    private static KeyPair primaryKeys;
    private static KeyPair secondaryKeys;

    @TempDir
    Path tempDir;

    @BeforeAll
    static void generateKeys() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        primaryKeys = generator.generateKeyPair();
        secondaryKeys = generator.generateKeyPair();
    }

    private static String signJwt(KeyPair keys, String alg, String kid, JsonObject payload) throws Exception {
        JsonObject header = new JsonObject();
        header.addProperty("typ", "JWT");
        header.addProperty("alg", alg);
        if (kid != null) {
            header.addProperty("kid", kid);
        }
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        String h = encoder.encodeToString(header.toString().getBytes(StandardCharsets.UTF_8));
        String p = encoder.encodeToString(payload.toString().getBytes(StandardCharsets.UTF_8));
        String signingInput = h + "." + p;
        if ("none".equals(alg)) {
            return signingInput + ".ignored";
        }
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(keys.getPrivate());
        signer.update(signingInput.getBytes(StandardCharsets.US_ASCII));
        String sig = encoder.encodeToString(signer.sign());
        return signingInput + "." + sig;
    }

    private static JsonObject primePayload(String product, Instant validFrom, Instant validUntil, int graceDays,
                                           String fingerprint, List<String> features) {
        JsonObject obj = new JsonObject();
        obj.addProperty("lid", "LIC-000123");
        obj.addProperty("cust", "CUST-0042");
        obj.addProperty("prd", product);
        obj.addProperty("pkg", "PRO");
        JsonArray arr = new JsonArray();
        features.forEach(arr::add);
        obj.add("features", arr);
        obj.addProperty("maxClients", 2);
        if (fingerprint != null) {
            obj.addProperty("fp", fingerprint);
        }
        obj.addProperty("validFrom", validFrom.getEpochSecond());
        obj.addProperty("validUntil", validUntil.getEpochSecond());
        obj.addProperty("graceDays", graceDays);
        return obj;
    }

    @Test
    void verifiesValidPrimeTokenAndSupportsKidAndRotation() throws Exception {
        Instant now = Instant.parse("2026-12-20T00:00:00Z");
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        JsonObject payload = primePayload("APIRO", now.minus(Duration.ofDays(1)),
                now.plus(Duration.ofDays(30)), 7, null, List.of("mcp", "mcp-write"));

        String keyed = signJwt(secondaryKeys, "RS256", "k2", payload);
        Rs256TokenVerifier byKid = new Rs256TokenVerifier(
                Map.of("k1", primaryKeys.getPublic(), "k2", secondaryKeys.getPublic()),
                List.of(),
                ClaimMapping.prime(),
                clock,
                Duration.ofMinutes(5),
                null);
        VerifiedToken verified = byKid.verify(keyed);
        assertEquals("LIC-000123", verified.licenseId());
        assertEquals("PRO", verified.tier());
        assertTrue(verified.hasFeature(Feature.MCP_SERVER));
        assertTrue(verified.hasFeature(Feature.MCP_PROPOSALS));

        String rotated = signJwt(secondaryKeys, "RS256", null, payload);
        Rs256TokenVerifier byFallback = new Rs256TokenVerifier(
                List.of(primaryKeys.getPublic(), secondaryKeys.getPublic()));
        assertEquals("APIRO", byFallback.verify(rotated).product());
    }

    @Test
    void rejectsNoneAlgorithmWrongKeyWrongProductAndTrailingDot() throws Exception {
        Instant now = Instant.now();
        JsonObject payload = primePayload("APIRO", now.minus(Duration.ofDays(1)),
                now.plus(Duration.ofDays(30)), 7, null, List.of("mcp"));
        Rs256TokenVerifier verifier = new Rs256TokenVerifier(List.of(primaryKeys.getPublic()));

        String noneToken = signJwt(primaryKeys, "none", null, payload);
        assertEquals(EntitlementResult.Reason.INVALID,
                assertThrows(TokenException.class, () -> verifier.verify(noneToken)).reason());

        String wrongKey = signJwt(secondaryKeys, "RS256", null, payload);
        assertEquals(EntitlementResult.Reason.INVALID,
                assertThrows(TokenException.class, () -> verifier.verify(wrongKey)).reason());

        String valid = signJwt(primaryKeys, "RS256", null, payload);
        assertEquals(EntitlementResult.Reason.INVALID,
                assertThrows(TokenException.class, () -> verifier.verify(valid + ".")).reason());

        JsonObject otherProduct = primePayload("ICPMS", now.minus(Duration.ofDays(1)),
                now.plus(Duration.ofDays(30)), 7, null, List.of("mcp"));
        String wrongPrd = signJwt(primaryKeys, "RS256", null, otherProduct);
        assertEquals(EntitlementResult.Reason.INVALID,
                assertThrows(TokenException.class, () -> verifier.verify(wrongPrd)).reason());
    }

    @Test
    void handlesFutureActivationGraceWindowExpiryAndMidSessionExpiration() throws Exception {
        Instant base = Instant.parse("2026-12-20T00:00:00Z");
        AtomicReference<Instant> current = new AtomicReference<>(base);
        Clock mutableClock = new Clock() {
            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return current.get();
            }
        };

        JsonObject futurePayload = primePayload("APIRO", base.plus(Duration.ofDays(2)),
                base.plus(Duration.ofDays(10)), 0, null, List.of("mcp"));
        Rs256TokenVerifier verifier = new Rs256TokenVerifier(
                Map.of(), List.of(primaryKeys.getPublic()), ClaimMapping.prime(),
                mutableClock, Duration.ofMinutes(5), null);
        assertEquals(EntitlementResult.Reason.INVALID,
                assertThrows(TokenException.class,
                        () -> verifier.verify(signJwt(primaryKeys, "RS256", null, futurePayload))).reason());

        JsonObject shortPayload = primePayload("APIRO", base.minus(Duration.ofDays(1)),
                base.plus(Duration.ofDays(1)), 3, null, List.of("mcp"));
        String token = signJwt(primaryKeys, "RS256", null, shortPayload);
        DefaultEntitlementService service = new DefaultEntitlementService(
                new ChainedTokenSource(List.of(() -> Optional.of(token))),
                verifier,
                new ClockGuard(tempDir.resolve("home-grace"), Duration.ofMinutes(5)),
                mutableClock,
                Duration.ofMinutes(5));

        EntitlementResult active = service.check(Feature.MCP_SERVER);
        assertTrue(active.allowed());
        assertFalse(active.inGracePeriod());

        current.set(base.plus(Duration.ofDays(2)));
        EntitlementResult grace = service.check(Feature.MCP_SERVER);
        assertTrue(grace.allowed());
        assertTrue(grace.inGracePeriod());
        assertEquals(2, grace.graceDaysRemaining());

        current.set(base.plus(Duration.ofDays(5)));
        EntitlementResult expired = service.check(Feature.MCP_SERVER);
        assertFalse(expired.allowed());
        assertEquals(EntitlementResult.Reason.EXPIRED, expired.reason());
    }

    @Test
    void enforcesClockRollbackAndOptionalFingerprint() throws Exception {
        Instant base = Instant.parse("2026-12-20T12:00:00Z");
        ClockGuard guard = new ClockGuard(tempDir.resolve("clock-home"), Duration.ofMinutes(5));
        assertTrue(guard.checkAndRecord(base));
        assertTrue(guard.checkAndRecord(base.minus(Duration.ofMinutes(3))));
        assertFalse(guard.checkAndRecord(base.minus(Duration.ofMinutes(10))));

        JsonObject fpPayload = primePayload("APIRO", base.minus(Duration.ofDays(1)),
                base.plus(Duration.ofDays(30)), 0, "device-hash-a", List.of("mcp"));
        String token = signJwt(primaryKeys, "RS256", null, fpPayload);
        Rs256TokenVerifier ciVerifier = new Rs256TokenVerifier(
                Map.of(), List.of(primaryKeys.getPublic()), ClaimMapping.prime(),
                Clock.fixed(base, ZoneOffset.UTC), Duration.ofMinutes(5), null);
        assertEquals("LIC-000123", ciVerifier.verify(token).licenseId());

        Rs256TokenVerifier otherDevice = new Rs256TokenVerifier(
                Map.of(), List.of(primaryKeys.getPublic()), ClaimMapping.prime(),
                Clock.fixed(base, ZoneOffset.UTC), Duration.ofMinutes(5), "device-hash-b");
        assertEquals(EntitlementResult.Reason.INVALID,
                assertThrows(TokenException.class, () -> otherDevice.verify(token)).reason());
    }

    private static final String DEVICE = SystemDeviceFingerprint.hash("test-machine");

    private static JsonObject icpmsStylePayload(Instant validFrom, Instant validUntil, String fingerprint) {
        JsonObject obj = new JsonObject();
        obj.addProperty("lid", "LIC-000123");
        obj.addProperty("cust", "CUST-0042");
        obj.addProperty("pkg", "PRO");
        obj.addProperty("maxClients", 2);
        obj.addProperty("maxSites", 1);
        obj.addProperty("maxGates", 1);
        JsonArray features = new JsonArray();
        features.add("mcp");
        obj.add("features", features);
        obj.addProperty("fp", fingerprint);
        obj.addProperty("validFrom", validFrom.getEpochSecond());
        obj.addProperty("validUntil", validUntil.getEpochSecond());
        obj.addProperty("graceDays", 7);
        return obj;
    }

    private Rs256TokenVerifier strictVerifier(Instant now, boolean allowAnyFingerprint) {
        return new Rs256TokenVerifier(
                Map.of(), List.of(primaryKeys.getPublic()), ClaimMapping.prime(),
                Clock.fixed(now, ZoneOffset.UTC), Duration.ofMinutes(5),
                LicenseRules.strict(allowAnyFingerprint), () -> DEVICE);
    }

    @Test
    void strictRulesAcceptIcpmsStyleTokenWithoutProductClaim() throws Exception {
        Instant now = Instant.parse("2026-12-20T00:00:00Z");
        JsonObject payload = icpmsStylePayload(now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(30)), DEVICE);
        VerifiedToken verified = strictVerifier(now, false).verify(signJwt(primaryKeys, "RS256", null, payload));
        assertEquals("LIC-000123", verified.licenseId());
        assertEquals("CUST-0042", verified.customerId());
        assertEquals("PRO", verified.tier());
        assertEquals("", verified.product());
        assertEquals(Integer.valueOf(2), verified.maxClients());
        assertTrue(verified.hasFeature(Feature.MCP_SERVER));
        assertEquals(7, verified.graceDays());
    }

    @Test
    void productClaimWhenPresentMustMatch() throws Exception {
        Instant now = Instant.parse("2026-12-20T00:00:00Z");
        Rs256TokenVerifier verifier = strictVerifier(now, false);
        JsonObject matching = icpmsStylePayload(now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(30)), DEVICE);
        matching.addProperty("prd", "APIRO");
        assertEquals("APIRO", verifier.verify(signJwt(primaryKeys, "RS256", null, matching)).product());

        JsonObject other = icpmsStylePayload(now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(30)), DEVICE);
        other.addProperty("prd", "ICPMS");
        assertEquals(EntitlementResult.Reason.INVALID, assertThrows(TokenException.class,
                () -> verifier.verify(signJwt(primaryKeys, "RS256", null, other))).reason());
    }

    @Test
    void strictRulesRejectMissingRequiredClaims() throws Exception {
        Instant now = Instant.parse("2026-12-20T00:00:00Z");
        Rs256TokenVerifier verifier = strictVerifier(now, false);
        for (String claim : List.of("lid", "cust", "pkg", "fp", "validFrom", "validUntil")) {
            JsonObject payload = icpmsStylePayload(now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(30)), DEVICE);
            payload.remove(claim);
            String token = signJwt(primaryKeys, "RS256", null, payload);
            TokenException error = assertThrows(TokenException.class, () -> verifier.verify(token), claim);
            assertEquals(EntitlementResult.Reason.INVALID, error.reason(), claim);
            assertTrue(error.getMessage().contains(claim), claim);
        }
    }

    @Test
    void rejectsValidityPeriodThatDoesNotEndAfterItStarts() throws Exception {
        Instant now = Instant.parse("2026-12-20T00:00:00Z");
        JsonObject payload = icpmsStylePayload(now.minus(Duration.ofDays(1)), now.minus(Duration.ofDays(1)), DEVICE);
        String token = signJwt(primaryKeys, "RS256", null, payload);
        assertEquals(EntitlementResult.Reason.INVALID, assertThrows(TokenException.class,
                () -> strictVerifier(now, false).verify(token)).reason());
    }

    @Test
    void strictRulesBindTokenToDeviceAndTreatAnyAsUnboundOnlyWhenAllowed() throws Exception {
        Instant now = Instant.parse("2026-12-20T00:00:00Z");
        Instant from = now.minus(Duration.ofDays(1));
        Instant until = now.plus(Duration.ofDays(30));

        String otherDevice = signJwt(primaryKeys, "RS256", null,
                icpmsStylePayload(from, until, SystemDeviceFingerprint.hash("another-machine")));
        TokenException mismatch = assertThrows(TokenException.class,
                () -> strictVerifier(now, true).verify(otherDevice));
        assertEquals(EntitlementResult.Reason.INVALID, mismatch.reason());
        assertTrue(mismatch.getMessage().contains("different device"));

        String unbound = signJwt(primaryKeys, "RS256", null,
                icpmsStylePayload(from, until, LicenseRules.ANY_FINGERPRINT));
        TokenException notAllowed = assertThrows(TokenException.class,
                () -> strictVerifier(now, false).verify(unbound));
        assertEquals(EntitlementResult.Reason.INVALID, notAllowed.reason());
        assertTrue(notAllowed.getMessage().contains("not bound"));
        assertEquals("LIC-000123", strictVerifier(now, true).verify(unbound).licenseId());
    }

    @Test
    void strictRulesKeepKeyAndGraceBehaviour() throws Exception {
        Instant now = Instant.parse("2026-12-20T00:00:00Z");
        JsonObject payload = icpmsStylePayload(now.minus(Duration.ofDays(40)), now.minus(Duration.ofDays(3)), DEVICE);
        String token = signJwt(primaryKeys, "RS256", null, payload);
        assertEquals("LIC-000123", strictVerifier(now, false).verify(token).licenseId());

        String wrongKey = signJwt(secondaryKeys, "RS256", null, payload);
        assertEquals(EntitlementResult.Reason.INVALID, assertThrows(TokenException.class,
                () -> strictVerifier(now, false).verify(wrongKey)).reason());

        Instant later = now.plus(Duration.ofDays(10));
        assertEquals(EntitlementResult.Reason.EXPIRED, assertThrows(TokenException.class,
                () -> strictVerifier(later, false).verify(token)).reason());
    }

    @Test
    void deviceFingerprintIsSha256OfPrefixedMachineId() {
        assertEquals("23a915203e44ca9d5a7a07c316fc903c3632ce3b002c47e4c821928eed08f609", DEVICE);
        SystemDeviceFingerprint system = new SystemDeviceFingerprint();
        String first = system.current();
        assertTrue(first.matches("[0-9a-f]{64}"));
        assertEquals(first, system.current());
        assertEquals(first, new SystemDeviceFingerprint().current());
    }

    @Test
    void chainsTokenSourcesInPriorityOrder() throws Exception {
        Path cliFile = tempDir.resolve("cli.token");
        Path localFile = tempDir.resolve("local.token");
        Files.writeString(cliFile, "file-tok");
        Files.writeString(localFile, "local-tok");

        ChainedTokenSource withEnv = new ChainedTokenSource(List.of(
                new EnvTokenSource("APIRO_LICENSE_TOKEN", name -> "env-tok"),
                new FileTokenSource(cliFile, "file"),
                new FileTokenSource(localFile, "local")));
        assertEquals("env-tok", withEnv.find().orElseThrow().token());
        assertEquals("env", withEnv.find().orElseThrow().sourceName());

        ChainedTokenSource withoutEnv = new ChainedTokenSource(List.of(
                new EnvTokenSource("APIRO_LICENSE_TOKEN", name -> null),
                new FileTokenSource(cliFile, "file"),
                new FileTokenSource(localFile, "local")));
        assertEquals("file-tok", withoutEnv.find().orElseThrow().token());
        assertEquals("file", withoutEnv.find().orElseThrow().sourceName());

        Files.delete(cliFile);
        assertEquals("local-tok", withoutEnv.find().orElseThrow().token());
        assertEquals("local", withoutEnv.find().orElseThrow().sourceName());
    }

    @Test
    void gatesToolsWhenMissingExpiredOrWithoutWriteFeature() throws Exception {
        Instant now = Instant.parse("2026-12-20T00:00:00Z");
        Clock fixed = Clock.fixed(now, ZoneOffset.UTC);
        McpServerConfig config = new McpServerConfig(
                Profile.EXPLORE, Set.of("shop"), false, Set.of(), 65536, tempDir.resolve("home"), "1.0.1");
        DefaultEntitlementService missing = new DefaultEntitlementService(
                new ChainedTokenSource(List.of()),
                new Rs256TokenVerifier(List.of(primaryKeys.getPublic())),
                new ClockGuard(tempDir.resolve("c1"), Duration.ofMinutes(5)),
                fixed,
                Duration.ofMinutes(5));
        McpServer missingServer = new McpServer(
                config, ProjectWorkspace.at(tempDir.resolve("home")), new DefaultPolicyEngine(), missing, "none");

        assertEquals(List.of("apiro_license_status"),
                missingServer.registry().list().stream().map(McpTool::name).toList());
        ToolResult denied = missingServer.registry().call(
                "apiro_overview", new JsonObject(), missingServer.context());
        assertTrue(denied.isError());
        assertEquals("LICENSE_REQUIRED", denied.error().code());

        ToolResult status = missingServer.registry().call(
                "apiro_license_status", new JsonObject(), missingServer.context());
        assertFalse(status.isError());
        assertFalse(status.structuredContent().get("allowed").getAsBoolean());

        JsonObject readOnlyPayload = primePayload("APIRO", now.minus(Duration.ofDays(1)),
                now.plus(Duration.ofDays(10)), 0, null, List.of("mcp"));
        String readOnlyToken = signJwt(primaryKeys, "RS256", null, readOnlyPayload);
        Rs256TokenVerifier verifier = new Rs256TokenVerifier(
                Map.of(), List.of(primaryKeys.getPublic()), ClaimMapping.prime(),
                fixed, Duration.ofMinutes(5), null);
        DefaultEntitlementService readOnlyService = new DefaultEntitlementService(
                new ChainedTokenSource(List.of(() -> Optional.of(readOnlyToken))),
                verifier,
                new ClockGuard(tempDir.resolve("c2"), Duration.ofMinutes(5)),
                fixed,
                Duration.ofMinutes(5));
        McpTool fakeAuthorTool = new McpTool() {
            @Override
            public String name() {
                return "apiro_propose_changes";
            }

            @Override
            public String title() {
                return "Propose";
            }

            @Override
            public String description() {
                return "Test author tool.";
            }

            @Override
            public Level level() {
                return Level.AUTHOR;
            }

            @Override
            public boolean readOnly() {
                return false;
            }

            @Override
            public JsonObject inputSchema() {
                return emptySchema();
            }

            @Override
            public JsonObject outputSchema() {
                return emptySchema();
            }

            @Override
            public ToolResult execute(JsonObject args, ToolContext context) {
                return ToolResult.ok("ok", new JsonObject());
            }
        };
        ToolRegistry buildRegistry = new ToolRegistry(
                List.of(new LicenseStatusTool(), fakeAuthorTool), Profile.BUILD, readOnlyService);
        assertEquals(List.of("apiro_license_status"),
                buildRegistry.list().stream().map(McpTool::name).toList());
        ToolContext ctx = new ToolContext(
                ProjectWorkspace.at(tempDir.resolve("home")),
                new DefaultPolicyEngine(),
                new PolicyContext(Set.of("shop"), false, Set.of(), Map.of(), 65536),
                Profile.BUILD,
                "1.0.1",
                readOnlyService,
                "env");
        ToolResult authorDenied = buildRegistry.call("apiro_propose_changes", new JsonObject(), ctx);
        assertTrue(authorDenied.isError());
        assertEquals("LICENSE_REQUIRED", authorDenied.error().code());
        assertFalse(authorDenied.text().contains(readOnlyToken));
        assertFalse(buildRegistry.call("apiro_license_status", new JsonObject(), ctx)
                .structuredContent().toString().contains(readOnlyToken));
    }

    private static JsonObject emptySchema() {
        JsonObject schema = new JsonObject();
        schema.addProperty("type", "object");
        schema.add("properties", new JsonObject());
        return schema;
    }

    @Test
    void revokesRunningServiceImmediatelyWhenLocalTokenFileIsRemoved() throws Exception {
        Instant now = Instant.parse("2026-12-20T00:00:00Z");
        Clock fixed = Clock.fixed(now, ZoneOffset.UTC);
        Path tokenFile = tempDir.resolve("license.token");
        JsonObject payload = primePayload(
                "APIRO",
                now.minus(Duration.ofDays(1)),
                now.plus(Duration.ofDays(10)),
                0,
                null,
                List.of("mcp"));
        Files.writeString(tokenFile, signJwt(primaryKeys, "RS256", null, payload));
        Rs256TokenVerifier verifier = new Rs256TokenVerifier(
                Map.of(), List.of(primaryKeys.getPublic()), ClaimMapping.prime(),
                fixed, Duration.ofMinutes(5), null);
        DefaultEntitlementService service = new DefaultEntitlementService(
                new ChainedTokenSource(List.of(new FileTokenSource(tokenFile, "local"))),
                verifier,
                new ClockGuard(tempDir.resolve("clock-live"), Duration.ofMinutes(5)),
                fixed,
                Duration.ofMinutes(5));

        assertTrue(service.check(Feature.MCP_SERVER).allowed());

        Files.deleteIfExists(tokenFile);
        EntitlementResult afterSignOut = service.check(Feature.MCP_SERVER);
        assertFalse(afterSignOut.allowed());
        assertEquals(EntitlementResult.Reason.MISSING, afterSignOut.reason());
    }

    @Test
    void parsesSignedLimitsAndNormalizesUnlimitedValuesAndRejectsInvalidLimits() throws Exception {
        Instant now = Instant.parse("2026-12-20T00:00:00Z");
        Rs256TokenVerifier verifier = strictVerifier(now, false);

        JsonObject payload = icpmsStylePayload(now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(30)), DEVICE);
        JsonObject limits = new JsonObject();
        limits.addProperty("maxOutputBytes", 16384);
        limits.addProperty("maxSendsPerSession", 200);
        limits.addProperty("maxRatePerMinute", -1);
        limits.addProperty("maxConcurrentRuns", 1);
        limits.addProperty("maxTimeoutSeconds", 60);
        limits.addProperty("maxProjects", 2);
        limits.addProperty("allowCustomLimits", false);
        limits.addProperty("allowAutoApply", false);
        limits.addProperty("allowLiveUnsafe", false);
        limits.addProperty("forceSuppressBodies", true);
        payload.add("limits", limits);

        VerifiedToken verified = verifier.verify(signJwt(primaryKeys, "RS256", null, payload));
        assertEquals(Integer.valueOf(16384), verified.limits().maxOutputBytes());
        assertEquals(Integer.valueOf(200), verified.limits().maxSendsPerSession());
        assertNull(verified.limits().maxRatePerMinute());
        assertEquals(Integer.valueOf(1), verified.limits().maxConcurrentRuns());
        assertEquals(Integer.valueOf(60), verified.limits().maxTimeoutSeconds());
        assertEquals(Integer.valueOf(2), verified.limits().maxProjects());
        assertEquals(Integer.valueOf(2), verified.limits().maxClients());
        assertFalse(verified.limits().allowsCustomLimits());
        assertFalse(verified.limits().allowsAutoApply());
        assertFalse(verified.limits().allowsLiveUnsafe());
        assertTrue(verified.limits().forcesSuppressBodies());
        assertTrue(verified.limits().hasAnyCap());

        assertEquals(8192, LicenseLimits.clamp(8192, verified.limits().maxOutputBytes()));
        assertEquals(16384, LicenseLimits.clamp(65536, verified.limits().maxOutputBytes()));
        assertEquals(65536, LicenseLimits.clamp(65536, null));
        assertEquals(60_000L, LicenseLimits.clampMillis(120_000L, verified.limits().maxTimeoutSeconds()));
        assertEquals(45_000L, LicenseLimits.clampMillis(45_000L, verified.limits().maxTimeoutSeconds()));

        JsonObject negativeLimit = icpmsStylePayload(now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(30)), DEVICE);
        JsonObject badNum = new JsonObject();
        badNum.addProperty("maxOutputBytes", -2);
        negativeLimit.add("limits", badNum);
        assertEquals(EntitlementResult.Reason.INVALID, assertThrows(TokenException.class,
                () -> verifier.verify(signJwt(primaryKeys, "RS256", null, negativeLimit))).reason());

        JsonObject nonObjectLimits = icpmsStylePayload(now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(30)), DEVICE);
        nonObjectLimits.addProperty("limits", "invalid");
        assertEquals(EntitlementResult.Reason.INVALID, assertThrows(TokenException.class,
                () -> verifier.verify(signJwt(primaryKeys, "RS256", null, nonObjectLimits))).reason());

        JsonObject nonBooleanFlag = icpmsStylePayload(now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(30)), DEVICE);
        JsonObject badBool = new JsonObject();
        badBool.addProperty("forceSuppressBodies", "yes");
        nonBooleanFlag.add("limits", badBool);
        assertEquals(EntitlementResult.Reason.INVALID, assertThrows(TokenException.class,
                () -> verifier.verify(signJwt(primaryKeys, "RS256", null, nonBooleanFlag))).reason());
    }

    @Test
    void fallsBackToLegacyDefaultsWhenLimitsClaimIsAbsentAndPreservesMaxClients() throws Exception {
        Instant now = Instant.parse("2026-12-20T00:00:00Z");
        JsonObject payload = icpmsStylePayload(now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(30)), DEVICE);
        VerifiedToken verified = strictVerifier(now, false).verify(signJwt(primaryKeys, "RS256", null, payload));
        assertNull(verified.limits().maxOutputBytes());
        assertNull(verified.limits().maxSendsPerSession());
        assertEquals(Integer.valueOf(2), verified.limits().maxClients());
        assertTrue(verified.limits().allowsCustomLimits());
        assertTrue(verified.limits().allowsAutoApply());
        assertTrue(verified.limits().allowsLiveUnsafe());
        assertFalse(verified.limits().forcesSuppressBodies());
    }

    @Test
    void selectsKeyByKidAllowsFallbackWithoutKidAndRejectsUnknownKid() throws Exception {
        Instant now = Instant.parse("2026-12-20T00:00:00Z");
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        Rs256TokenVerifier verifier = new Rs256TokenVerifier(
                Map.of(Rs256TokenVerifier.DEFAULT_KEY_ID, primaryKeys.getPublic(), "k2", secondaryKeys.getPublic()),
                List.of(primaryKeys.getPublic()),
                ClaimMapping.prime(),
                clock,
                Duration.ofMinutes(5),
                LicenseRules.strict(false),
                () -> DEVICE);
        JsonObject payload = icpmsStylePayload(now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(30)), DEVICE);

        String matchingKid = signJwt(secondaryKeys, "RS256", "k2", payload);
        assertEquals("LIC-000123", verifier.verify(matchingKid).licenseId());

        String noKidLegacy = signJwt(primaryKeys, "RS256", null, payload);
        assertEquals("LIC-000123", verifier.verify(noKidLegacy).licenseId());

        String unknownKid = signJwt(primaryKeys, "RS256", "unknown-key", payload);
        assertEquals(EntitlementResult.Reason.INVALID, assertThrows(TokenException.class,
                () -> verifier.verify(unknownKid)).reason());
    }

    @Test
    void propagatesLimitsThroughEntitlementResultAndLicenseStatusTool() throws Exception {
        Instant now = Instant.parse("2026-12-20T00:00:00Z");
        Clock fixed = Clock.fixed(now, ZoneOffset.UTC);
        JsonObject payload = icpmsStylePayload(now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(30)), DEVICE);
        JsonObject limits = new JsonObject();
        limits.addProperty("maxOutputBytes", 8192);
        limits.addProperty("maxSendsPerSession", 50);
        limits.addProperty("allowAutoApply", false);
        limits.addProperty("forceSuppressBodies", true);
        payload.add("limits", limits);
        String token = signJwt(primaryKeys, "RS256", "k1", payload);
        Rs256TokenVerifier verifier = new Rs256TokenVerifier(
                Map.of("k1", primaryKeys.getPublic()),
                List.of(),
                ClaimMapping.prime(),
                fixed,
                Duration.ofMinutes(5),
                LicenseRules.strict(false),
                () -> DEVICE);
        DefaultEntitlementService service = new DefaultEntitlementService(
                new ChainedTokenSource(List.of(() -> Optional.of(token))),
                verifier,
                new ClockGuard(tempDir.resolve("clock-limits"), Duration.ofMinutes(5)),
                fixed,
                Duration.ofMinutes(5));

        EntitlementResult ent = service.check(Feature.MCP_SERVER);
        assertTrue(ent.allowed());
        assertEquals(Integer.valueOf(8192), ent.limits().maxOutputBytes());
        assertEquals(Integer.valueOf(50), ent.limits().maxSendsPerSession());
        assertFalse(ent.limits().allowsAutoApply());
        assertTrue(ent.limits().forcesSuppressBodies());

        ToolContext ctx = new ToolContext(
                ProjectWorkspace.at(tempDir.resolve("home-limits")),
                new DefaultPolicyEngine(),
                new PolicyContext(Set.of("shop"), false, Set.of(), Map.of(), 8192, Map.of(), Set.of(), true, Set.of()),
                Profile.EXPLORE,
                "1.0.1",
                service,
                "env");
        ToolResult status = new LicenseStatusTool().execute(new JsonObject(), ctx);
        assertFalse(status.isError());
        JsonObject sc = status.structuredContent();
        assertEquals(2, sc.get("maxClients").getAsInt());
        assertEquals(8192, sc.getAsJsonObject("limits").get("maxOutputBytes").getAsInt());
        assertEquals(50, sc.getAsJsonObject("limits").get("maxSendsPerSession").getAsInt());
        assertFalse(sc.getAsJsonObject("limits").get("allowAutoApply").getAsBoolean());
        assertTrue(sc.getAsJsonObject("limits").get("forceSuppressBodies").getAsBoolean());
        assertEquals(8192, sc.getAsJsonObject("effectiveLimits").get("outputBytes").getAsInt());
        assertTrue(sc.getAsJsonObject("effectiveLimits").get("globalSuppressBodies").getAsBoolean());
        assertEquals(1, sc.getAsJsonObject("effectiveLimits").get("exposedProjectCount").getAsInt());
        assertTrue(sc.getAsJsonObject("effectiveLimits").has("timeoutSeconds"));
        assertTrue(sc.getAsJsonObject("effectiveLimits").has("toolRateLimitPerMinute"));
        assertTrue(sc.has("usageToday"));
        assertTrue(sc.has("resetsAt"));
    }

    @Test
    void gatesGranularFeaturesStrictlyForV2TokensAndPreservesLegacyV1Compatibility() throws Exception {
        Instant now = Instant.parse("2026-12-20T00:00:00Z");
        Rs256TokenVerifier verifier = strictVerifier(now, false);

        JsonObject legacyV1 = icpmsStylePayload(now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(30)), DEVICE);
        VerifiedToken v1Token = verifier.verify(signJwt(primaryKeys, "RS256", null, legacyV1));
        assertEquals(1, v1Token.schemaVersion());
        assertTrue(v1Token.hasFeature(Feature.MCP_MOCK));
        assertTrue(v1Token.hasFeature(Feature.MCP_EXECUTE));
        assertTrue(v1Token.hasFeature(Feature.MCP_UNSAFE));
        assertFalse(v1Token.hasFeature(Feature.MCP_AUTO_APPLY));

        JsonArray v1Write = new JsonArray();
        v1Write.add("mcp");
        v1Write.add("mcp-write");
        legacyV1.add("features", v1Write);
        VerifiedToken v1WriteToken = verifier.verify(signJwt(primaryKeys, "RS256", null, legacyV1));
        assertTrue(v1WriteToken.hasFeature(Feature.MCP_AUTO_APPLY));

        JsonObject v2Payload = icpmsStylePayload(now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(30)), DEVICE);
        v2Payload.addProperty("v", 2);
        JsonArray v2Features = new JsonArray();
        v2Features.add("mcp");
        v2Features.add("mcp-mock");
        v2Payload.add("features", v2Features);
        VerifiedToken v2Token = verifier.verify(signJwt(primaryKeys, "RS256", null, v2Payload));
        assertEquals(2, v2Token.schemaVersion());
        assertTrue(v2Token.hasFeature(Feature.MCP_SERVER));
        assertTrue(v2Token.hasFeature(Feature.MCP_MOCK));
        assertFalse(v2Token.hasFeature(Feature.MCP_EXECUTE));
        assertFalse(v2Token.hasFeature(Feature.MCP_PROPOSALS));
        assertFalse(v2Token.hasFeature(Feature.MCP_AUTO_APPLY));
        assertFalse(v2Token.hasFeature(Feature.MCP_UNSAFE));

        JsonObject badVersion = icpmsStylePayload(now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(30)), DEVICE);
        badVersion.addProperty("v", 0);
        assertEquals(EntitlementResult.Reason.INVALID, assertThrows(TokenException.class,
                () -> verifier.verify(signJwt(primaryKeys, "RS256", null, badVersion))).reason());
    }

    @Test
    void persistsDailyUsageLedgerHandlesUtcRolloverAndBlocksClockRollbackReset() {
        Path ledgerHome = tempDir.resolve("usage-home");
        AtomicReference<Instant> current = new AtomicReference<>(Instant.parse("2026-12-20T23:55:00Z"));
        Clock mutableClock = new Clock() {
            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return current.get();
            }
        };

        UsageLedger ledger = UsageLedger.at(ledgerHome, "LIC-1", mutableClock);
        assertEquals("2026-12-21T00:00:00Z", ledger.resetsAt());
        assertTrue(ledger.tryConsumeSend(1, 2));
        assertTrue(ledger.tryConsumeSend(1, 2));
        assertFalse(ledger.tryConsumeSend(1, 2));
        assertTrue(ledger.tryConsumeProposal(1, 1));
        assertFalse(ledger.tryConsumeProposal(1, 1));
        assertFalse(ledger.tryConsumeProposal(1, 0));
        assertTrue(ledger.tryRecordToolOutput(100L, 150));
        assertFalse(ledger.tryRecordToolOutput(100L, 150));

        UsageLedger.Snapshot snap = ledger.snapshot();
        assertEquals("2026-12-20", snap.date());
        assertEquals(2, snap.sends());
        assertEquals(1, snap.proposals());
        assertEquals(100L, snap.outputBytes());
        assertEquals(25L, snap.estimatedTokens());
        assertEquals(2, snap.toolCalls());

        current.set(Instant.parse("2026-12-19T12:00:00Z"));
        assertFalse(ledger.tryConsumeSend(1, 2));
        assertEquals(2, ledger.snapshot().sends());

        current.set(Instant.parse("2026-12-21T00:01:00Z"));
        assertTrue(ledger.tryConsumeSend(1, 2));
        UsageLedger.Snapshot rolled = ledger.snapshot();
        assertEquals("2026-12-21", rolled.date());
        assertEquals(1, rolled.sends());
        assertEquals(0, rolled.proposals());
        assertEquals(0L, rolled.outputBytes());
    }

    @Test
    void enforcesToolRateLimitAndDailyOutputQuotaWhileExemptingLicenseStatus() throws Exception {
        Instant now = Instant.parse("2026-12-20T00:00:00Z");
        Clock fixed = Clock.fixed(now, ZoneOffset.UTC);
        JsonObject payload = icpmsStylePayload(now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(30)), DEVICE);
        payload.addProperty("v", 2);
        JsonArray features = new JsonArray();
        features.add("mcp");
        payload.add("features", features);
        JsonObject limits = new JsonObject();
        limits.addProperty("maxDailyOutputBytes", 30);
        limits.addProperty("maxToolCallsPerMinute", 2);
        payload.add("limits", limits);
        String token = signJwt(primaryKeys, "RS256", "k1", payload);
        Rs256TokenVerifier verifier = new Rs256TokenVerifier(
                Map.of("k1", primaryKeys.getPublic()),
                List.of(),
                ClaimMapping.prime(),
                fixed,
                Duration.ofMinutes(5),
                LicenseRules.strict(false),
                () -> DEVICE);
        DefaultEntitlementService service = new DefaultEntitlementService(
                new ChainedTokenSource(List.of(() -> Optional.of(token))),
                verifier,
                new ClockGuard(tempDir.resolve("clock-quota"), Duration.ofMinutes(5)),
                fixed,
                Duration.ofMinutes(5));

        McpTool readTool = new McpTool() {
            @Override
            public String name() {
                return "apiro_test_read";
            }

            @Override
            public String title() {
                return "Test Read";
            }

            @Override
            public String description() {
                return "Returns test payload.";
            }

            @Override
            public Level level() {
                return Level.ORIENT;
            }

            @Override
            public boolean readOnly() {
                return true;
            }

            @Override
            public JsonObject inputSchema() {
                return emptySchema();
            }

            @Override
            public JsonObject outputSchema() {
                return emptySchema();
            }

            @Override
            public ToolResult execute(JsonObject args, ToolContext context) {
                JsonObject out = new JsonObject();
                out.addProperty("data", "1234567890");
                return ToolResult.ok("ok", out);
            }
        };

        McpTool mockTool = new McpTool() {
            @Override
            public String name() {
                return "apiro_mock_start";
            }

            @Override
            public String title() {
                return "Mock";
            }

            @Override
            public String description() {
                return "Mock tool.";
            }

            @Override
            public Level level() {
                return Level.MOCK;
            }

            @Override
            public boolean readOnly() {
                return false;
            }

            @Override
            public JsonObject inputSchema() {
                return emptySchema();
            }

            @Override
            public JsonObject outputSchema() {
                return emptySchema();
            }

            @Override
            public ToolResult execute(JsonObject args, ToolContext context) {
                return ToolResult.ok("ok", new JsonObject());
            }
        };

        ToolRegistry registry = new ToolRegistry(
                List.of(new LicenseStatusTool(), readTool, mockTool), Profile.FULL, service);
        assertEquals(List.of("apiro_license_status", "apiro_test_read"),
                registry.list().stream().map(McpTool::name).toList());

        UsageLedger ledger = UsageLedger.at(tempDir.resolve("quota-home"), "LIC-000123", fixed);
        ExecutionGuard guard = new ExecutionGuard(10_000L, 1, 10, 10, () -> 1_000L, 2);
        ExecutionContext exec = new ExecutionContext(null, guard, AuditLog.noop(), null, ledger);
        ToolContext ctx = new ToolContext(
                ProjectWorkspace.at(tempDir.resolve("quota-home")),
                new DefaultPolicyEngine(),
                new PolicyContext(Set.of("shop"), false, Set.of(), Map.of(), 65536),
                Profile.FULL,
                "1.0.1",
                service,
                "env",
                exec,
                null,
                null);

        ToolResult first = registry.call("apiro_test_read", new JsonObject(), ctx);
        assertFalse(first.isError());
        ToolResult second = registry.call("apiro_test_read", new JsonObject(), ctx);
        assertTrue(second.isError());
        assertEquals("QUOTA_EXCEEDED", second.error().code());
        ToolResult third = registry.call("apiro_test_read", new JsonObject(), ctx);
        assertTrue(third.isError());
        assertEquals("RATE_LIMITED", third.error().code());

        ToolResult status = registry.call("apiro_license_status", new JsonObject(), ctx);
        assertFalse(status.isError());
        assertEquals(2, status.structuredContent().getAsJsonObject("usageToday").get("toolCalls").getAsInt());
        assertEquals("2026-12-21T00:00:00Z", status.structuredContent().get("resetsAt").getAsString());
    }

    @Test
    void loadsBundledPublicKeysFromClasspathResources() throws Exception {
        Rs256TokenVerifier.EmbeddedKeySet keySet = Rs256TokenVerifier.loadEmbeddedKeySet();
        assertEquals(Rs256TokenVerifier.DEFAULT_KEY_ID, keySet.defaultKeyId());
        assertTrue(keySet.keysById().containsKey(Rs256TokenVerifier.DEFAULT_KEY_ID));
        assertFalse(keySet.fallbackKeys().isEmpty());
        assertEquals(keySet.keysById().get(Rs256TokenVerifier.DEFAULT_KEY_ID), keySet.fallbackKeys().get(0));

        Rs256TokenVerifier embedded = Rs256TokenVerifier.withEmbeddedKeys(true, () -> DEVICE);
        Instant now = Instant.now();
        JsonObject payload = icpmsStylePayload(now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(30)), DEVICE);
        String wrongKey = signJwt(secondaryKeys, "RS256", Rs256TokenVerifier.DEFAULT_KEY_ID, payload);
        assertEquals(EntitlementResult.Reason.INVALID,
                assertThrows(TokenException.class, () -> embedded.verify(wrongKey)).reason());
    }

    @Test
    void enforcesConcurrentClientSlotsAndReleasesOnClose() {
        Path home = tempDir.resolve("slots-home");
        assertFalse(ClientSlotLock.acquire(home, null).isHeld());
        assertThrows(IllegalStateException.class, () -> ClientSlotLock.acquire(home, 0));

        try (ClientSlotLock first = ClientSlotLock.acquire(home, 2);
             ClientSlotLock second = ClientSlotLock.acquire(home, 2)) {
            assertTrue(first.isHeld());
            assertTrue(second.isHeld());
            assertEquals(0, first.slotIndex());
            assertEquals(1, second.slotIndex());
            assertThrows(IllegalStateException.class, () -> ClientSlotLock.acquire(home, 2));
        }

        try (ClientSlotLock reopened = ClientSlotLock.acquire(home, 2)) {
            assertTrue(reopened.isHeld());
            assertEquals(0, reopened.slotIndex());
        }
    }

    @Test
    void blocksUsageLedgerTamperingAndRespectsClockGuardHighWaterMark() throws Exception {
        Path home = tempDir.resolve("usage-hardened");
        Clock dayOne = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC);
        UsageLedger ledger = UsageLedger.at(home, "LIC-SECURE", dayOne);
        assertTrue(ledger.tryConsumeSend(1, 5));

        Path usageFile = home.resolve(UsageLedger.FILE_NAME);
        String raw = Files.readString(usageFile, StandardCharsets.UTF_8);
        assertTrue(raw.contains("\"integrity\""));
        String tampered = raw.replace("\"sends\": 1", "\"sends\": 0");
        Files.writeString(usageFile, tampered, StandardCharsets.UTF_8);

        assertFalse(ledger.tryConsumeSend(1, 5));
        assertFalse(ledger.tryConsumeProposal(1, 5));
        assertFalse(ledger.tryRecordToolOutput(10L, 1000));

        Files.deleteIfExists(usageFile);
        Clock dayTwo = Clock.fixed(Instant.parse("2026-12-21T10:00:00Z"), ZoneOffset.UTC);
        ClockGuard guard = new ClockGuard(home, Duration.ofMinutes(5));
        assertTrue(guard.checkAndRecord(dayTwo.instant()));
        assertTrue(guard.lastSeen().isPresent());

        UsageLedger rolledBackLedger = UsageLedger.at(home, "LIC-SECURE", dayOne);
        assertEquals("2026-12-21", rolledBackLedger.snapshot().date());
        assertTrue(rolledBackLedger.tryConsumeSend(1, 5));
        assertEquals("2026-12-21", rolledBackLedger.snapshot().date());
    }

    @Test
    void validatesOnlineTokenModeAndShortExpirationWithoutBypassingFingerprint() throws Exception {
        Instant now = Instant.parse("2026-12-20T00:00:00Z");
        Rs256TokenVerifier verifier = strictVerifier(now, false);

        JsonObject validOnline = icpmsStylePayload(
                now.minus(Duration.ofHours(1)), now.plus(Duration.ofDays(30)), DEVICE);
        validOnline.addProperty("mode", "ONLINE");
        validOnline.addProperty("cid", "client-1");
        validOnline.addProperty("exp", now.plus(Duration.ofHours(72)).getEpochSecond());
        VerifiedToken verified = verifier.verify(signJwt(primaryKeys, "RS256", null, validOnline));
        assertEquals(now.plus(Duration.ofHours(72)), verified.validUntil());
        assertEquals(0, verified.graceDays());

        JsonObject missingExp = icpmsStylePayload(
                now.minus(Duration.ofHours(1)), now.plus(Duration.ofDays(30)), DEVICE);
        missingExp.addProperty("mode", "ONLINE");
        assertEquals(EntitlementResult.Reason.INVALID, assertThrows(TokenException.class,
                () -> verifier.verify(signJwt(primaryKeys, "RS256", null, missingExp))).reason());

        JsonObject expiredOnline = icpmsStylePayload(
                now.minus(Duration.ofDays(5)), now.plus(Duration.ofDays(30)), DEVICE);
        expiredOnline.addProperty("mode", "ONLINE");
        expiredOnline.addProperty("exp", now.minus(Duration.ofHours(1)).getEpochSecond());
        assertEquals(EntitlementResult.Reason.EXPIRED, assertThrows(TokenException.class,
                () -> verifier.verify(signJwt(primaryKeys, "RS256", null, expiredOnline))).reason());

        JsonObject anyFpOnline = icpmsStylePayload(
                now.minus(Duration.ofHours(1)), now.plus(Duration.ofDays(30)), LicenseRules.ANY_FINGERPRINT);
        anyFpOnline.addProperty("mode", "ONLINE");
        anyFpOnline.addProperty("exp", now.plus(Duration.ofHours(72)).getEpochSecond());
        assertEquals(EntitlementResult.Reason.INVALID, assertThrows(TokenException.class,
                () -> verifier.verify(signJwt(primaryKeys, "RS256", null, anyFpOnline))).reason());
        assertEquals("LIC-000123", strictVerifier(now, true).verify(signJwt(primaryKeys, "RS256", null, anyFpOnline)).licenseId());
    }
}
