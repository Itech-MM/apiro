package io.github.itech_mm.apiro.mcp.license;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class DefaultEntitlementService implements EntitlementService {

    public static final String LOCAL_TOKEN_FILE = "license.token";

    private final ChainedTokenSource tokenSource;
    private final TokenVerifier verifier;
    private final ClockGuard clockGuard;
    private final Clock clock;
    private final Duration clockSkew;

    private volatile boolean loaded;
    private volatile String cachedRawToken;
    private volatile VerifiedToken cachedToken;
    private volatile EntitlementResult cachedFailure;
    private volatile String lastSourceName = "none";

    public DefaultEntitlementService(
            ChainedTokenSource tokenSource,
            TokenVerifier verifier,
            ClockGuard clockGuard,
            Clock clock,
            Duration clockSkew) {
        this.tokenSource = tokenSource;
        this.verifier = verifier;
        this.clockGuard = clockGuard;
        this.clock = clock == null ? Clock.systemUTC() : clock;
        this.clockSkew = clockSkew == null ? Rs256TokenVerifier.DEFAULT_CLOCK_SKEW : clockSkew;
    }

    public static DefaultEntitlementService standard(Path workspaceHome, Path licenseFile) {
        List<LicenseTokenSource> sources = new ArrayList<>();
        sources.add(new EnvTokenSource());
        if (licenseFile != null) {
            sources.add(new FileTokenSource(licenseFile, "file"));
        }
        if (workspaceHome != null) {
            sources.add(new FileTokenSource(workspaceHome.resolve(LOCAL_TOKEN_FILE), "local"));
        }
        boolean allowAnyFingerprint = Boolean.parseBoolean(System.getenv(LicenseRules.ALLOW_ANY_FINGERPRINT_ENV));
        return new DefaultEntitlementService(
                new ChainedTokenSource(sources),
                Rs256TokenVerifier.withEmbeddedKeys(allowAnyFingerprint, new SystemDeviceFingerprint()),
                new ClockGuard(workspaceHome, Rs256TokenVerifier.DEFAULT_CLOCK_SKEW),
                Clock.systemUTC(),
                Rs256TokenVerifier.DEFAULT_CLOCK_SKEW);
    }

    public String tokenSourceName() {
        ensureLoaded();
        return lastSourceName;
    }

    @Override
    public synchronized void refresh() {
        loaded = false;
        cachedRawToken = null;
        cachedToken = null;
        cachedFailure = null;
        lastSourceName = "none";
    }

    @Override
    public EntitlementResult check(Feature feature) {
        ensureLoaded();
        Instant now = clock.instant();
        if (clockGuard != null && !clockGuard.checkAndRecord(now)) {
            return new EntitlementResult(
                    false,
                    EntitlementResult.Reason.CLOCK,
                    "",
                    null,
                    "System clock appears to have moved backwards.");
        }
        if (cachedFailure != null) {
            return cachedFailure;
        }
        VerifiedToken token = cachedToken;
        if (token == null) {
            return new EntitlementResult(
                    false,
                    EntitlementResult.Reason.MISSING,
                    "",
                    null,
                    "No active license found.");
        }
        Instant graceEnd = token.validUntil().plus(Duration.ofDays(token.graceDays()));
        if (now.minus(clockSkew).isAfter(graceEnd)) {
            return new EntitlementResult(
                    false,
                    EntitlementResult.Reason.EXPIRED,
                    token.tier(),
                    token.validUntil(),
                    "License expired on " + token.validUntil() + ". Import a renewed token from PRIME.",
                    false,
                    0,
                    token.features(),
                    token.limits(),
                    token.licenseId());
        }
        boolean inGrace = now.isAfter(token.validUntil());
        int graceRemaining = 0;
        if (inGrace) {
            long secondsLeft = Math.max(0, Duration.between(now, graceEnd).getSeconds());
            graceRemaining = (int) Math.ceil(secondsLeft / 86400.0);
        }
        if (feature != null && !token.hasFeature(feature)) {
            return new EntitlementResult(
                    false,
                    EntitlementResult.Reason.NOT_ENTITLED,
                    token.tier(),
                    token.validUntil(),
                    "License does not include feature '" + feature.claimValue() + "'.",
                    inGrace,
                    graceRemaining,
                    token.features(),
                    token.limits(),
                    token.licenseId());
        }
        String message = inGrace
                ? "License expired on " + token.validUntil() + "; " + graceRemaining
                        + " grace day(s) remaining. Renew soon."
                : "License is active.";
        return new EntitlementResult(
                true,
                EntitlementResult.Reason.OK,
                token.tier(),
                token.validUntil(),
                message,
                inGrace,
                graceRemaining,
                token.features(),
                token.limits(),
                token.licenseId());
    }

    private void ensureLoaded() {
        Optional<ChainedTokenSource.Found> found = tokenSource.find();
        if (found.isEmpty()) {
            if (loaded && cachedRawToken == null && "none".equals(lastSourceName)) {
                return;
            }
            synchronized (this) {
                cachedFailure = new EntitlementResult(
                        false,
                        EntitlementResult.Reason.MISSING,
                        "",
                        null,
                        "No active license found.");
                cachedToken = null;
                cachedRawToken = null;
                lastSourceName = "none";
                loaded = true;
            }
            return;
        }
        String raw = found.get().token();
        String source = found.get().sourceName();
        if (loaded && raw.equals(cachedRawToken) && source.equals(lastSourceName)) {
            return;
        }
        synchronized (this) {
            if (loaded && raw.equals(cachedRawToken) && source.equals(lastSourceName)) {
                return;
            }
            try {
                VerifiedToken verified = verifier.verify(raw);
                cachedToken = verified;
                cachedFailure = null;
            } catch (TokenException error) {
                cachedFailure = new EntitlementResult(
                        false,
                        error.reason(),
                        "",
                        null,
                        error.getMessage());
                cachedToken = null;
            }
            lastSourceName = source;
            cachedRawToken = raw;
            loaded = true;
        }
    }
}
