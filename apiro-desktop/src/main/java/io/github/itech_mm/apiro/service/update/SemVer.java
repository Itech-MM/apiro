package io.github.itech_mm.apiro.service.update;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Semantic version parser and comparator (SemVer 2.0 subset) supporting optional leading {@code v},
 * pre-release identifiers, and ignored build metadata.
 */
public record SemVer(int major, int minor, int patch, String preRelease) implements Comparable<SemVer> {

    private static final Pattern PATTERN = Pattern.compile(
            "^v?(\\d+)\\.(\\d+)(?:\\.(\\d+))?(?:-([0-9A-Za-z.-]+))?(?:\\+[0-9A-Za-z.-]+)?$");

    public SemVer {
        preRelease = preRelease == null ? "" : preRelease.trim();
    }

    public static Optional<SemVer> parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        Matcher m = PATTERN.matcher(raw.trim());
        if (!m.matches()) {
            return Optional.empty();
        }
        try {
            int maj = Integer.parseInt(m.group(1));
            int min = Integer.parseInt(m.group(2));
            int pat = m.group(3) == null ? 0 : Integer.parseInt(m.group(3));
            String pre = m.group(4) == null ? "" : m.group(4);
            return Optional.of(new SemVer(maj, min, pat, pre));
        } catch (NumberFormatException error) {
            return Optional.empty();
        }
    }

    public boolean isPreRelease() {
        return !preRelease.isEmpty();
    }

    public boolean isNewerThan(SemVer other) {
        return other != null && compareTo(other) > 0;
    }

    @Override
    public int compareTo(SemVer other) {
        int c = Integer.compare(major, other.major);
        if (c != 0) {
            return c;
        }
        c = Integer.compare(minor, other.minor);
        if (c != 0) {
            return c;
        }
        c = Integer.compare(patch, other.patch);
        if (c != 0) {
            return c;
        }
        boolean thisPre = isPreRelease();
        boolean otherPre = other.isPreRelease();
        if (!thisPre && !otherPre) {
            return 0;
        }
        if (!thisPre) {
            return 1; // stable > pre-release
        }
        if (!otherPre) {
            return -1;
        }
        String[] a = preRelease.split("\\.");
        String[] b = other.preRelease.split("\\.");
        int len = Math.min(a.length, b.length);
        for (int i = 0; i < len; i++) {
            int cmp = compareIdentifier(a[i], b[i]);
            if (cmp != 0) {
                return cmp;
            }
        }
        return Integer.compare(a.length, b.length);
    }

    private static int compareIdentifier(String left, String right) {
        boolean leftNum = isDigits(left);
        boolean rightNum = isDigits(right);
        if (leftNum && rightNum) {
            return Long.compare(Long.parseLong(left), Long.parseLong(right));
        }
        if (leftNum) {
            return -1;
        }
        if (rightNum) {
            return 1;
        }
        return left.compareTo(right);
    }

    private static boolean isDigits(String s) {
        if (s == null || s.isEmpty()) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            if (!Character.isDigit(s.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    @Override
    public String toString() {
        String base = major + "." + minor + "." + patch;
        return preRelease.isEmpty() ? base : base + "-" + preRelease;
    }
}
