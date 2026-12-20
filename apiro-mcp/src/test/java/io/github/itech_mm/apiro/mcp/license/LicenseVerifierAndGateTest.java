package io.github.itech_mm.apiro.mcp.license;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpServer;
import io.github.itech_mm.apiro.mcp.McpServerConfig;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.Profile;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolRegistry;
import io.github.itech_mm.apiro.mcp.ToolResult;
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
}
