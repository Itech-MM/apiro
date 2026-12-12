package io.github.itech_mm.apiro.service.settings;

import java.util.Locale;

/**
 * Measurement unit for the Scenario Diagram background grid.
 */
public enum GridUnit {
    PX("px", "Pixels (px)", 20.0, 5, false),
    CM("cm", "Centimeters (cm)", 1.0, 5, true),
    MM("mm", "Millimeters (mm)", 5.0, 5, true),
    IN("in", "Inches (in)", 0.25, 4, true),
    PT("pt", "Points (pt)", 15.0, 5, true);

    public static final int DEFAULT_DPI = 96;
    public static final int MIN_DPI = 36;
    public static final int MAX_DPI = 600;
    public static final double MIN_WORLD_PIXELS = 8.0;
    public static final double MAX_WORLD_PIXELS = 1000.0;
    public static final int DEFAULT_MAJOR_EVERY = 5;
    public static final int MIN_MAJOR_EVERY = 1;
    public static final int MAX_MAJOR_EVERY = 20;

    private final String key;
    private final String displayName;
    private final double defaultSpacing;
    private final int defaultMajorEvery;
    private final boolean physical;

    GridUnit(String key, String displayName, double defaultSpacing, int defaultMajorEvery, boolean physical) {
        this.key = key;
        this.displayName = displayName;
        this.defaultSpacing = defaultSpacing;
        this.defaultMajorEvery = defaultMajorEvery;
        this.physical = physical;
    }

    public String key() {
        return key;
    }

    public String displayName() {
        return displayName;
    }

    public double defaultSpacing() {
        return defaultSpacing;
    }

    public int defaultMajorEvery() {
        return defaultMajorEvery;
    }

    public boolean physical() {
        return physical;
    }

    /**
     * Converts a spacing value expressed in this unit to world pixels at the given reference DPI.
     */
    public double toPixels(double spacing, int dpi) {
        double safeSpacing = Double.isFinite(spacing) && spacing > 0 ? spacing : defaultSpacing;
        int safeDpi = Math.max(MIN_DPI, Math.min(MAX_DPI, dpi));
        return switch (this) {
            case PX -> safeSpacing;
            case CM -> safeSpacing * (safeDpi / 2.54);
            case MM -> safeSpacing * (safeDpi / 25.4);
            case IN -> safeSpacing * safeDpi;
            case PT -> safeSpacing * (safeDpi / 72.0);
        };
    }

    /**
     * Computes screen-space grid spacing for a zoom factor strictly by multiplying world spacing by zoom
     * (no automatic step jumps).
     */
    public double scaledPixels(double spacing, int dpi, double zoom) {
        double world = Math.max(MIN_WORLD_PIXELS, toPixels(spacing, dpi));
        double safeZoom = Double.isFinite(zoom) && zoom > 0 ? zoom : 1.0;
        return world * safeZoom;
    }

    public String formatValue(double value) {
        if (!Double.isFinite(value)) {
            return formatNumber(defaultSpacing) + " " + key;
        }
        return formatNumber(value) + " " + key;
    }

    public String describe(double spacing, int dpi, int majorEvery) {
        int safeDpi = Math.max(MIN_DPI, Math.min(MAX_DPI, dpi));
        int safeMajor = Math.max(MIN_MAJOR_EVERY, Math.min(MAX_MAJOR_EVERY, majorEvery));
        double px = toPixels(spacing, safeDpi);
        String base = physical
                ? String.format(Locale.ROOT, "%s (%.1f px @ %d DPI)", formatValue(spacing), px, safeDpi)
                : formatValue(spacing);
        if (safeMajor <= 1) {
            return base;
        }
        return base + " · major ×" + safeMajor + " (" + formatValue(spacing * safeMajor) + ")";
    }

    public static String formatNumber(double value) {
        if (!Double.isFinite(value)) {
            return "0";
        }
        if (Math.abs(value - Math.rint(value)) < 1e-6) {
            return String.valueOf((long) Math.rint(value));
        }
        String text = String.format(Locale.ROOT, "%.3f", value);
        int end = text.length();
        while (end > 0 && text.charAt(end - 1) == '0') {
            end--;
        }
        if (end > 0 && text.charAt(end - 1) == '.') {
            end--;
        }
        return text.substring(0, end);
    }

    public static GridUnit fromKey(String raw) {
        if (raw == null || raw.isBlank()) {
            return PX;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        for (GridUnit unit : values()) {
            if (unit.key.equals(normalized) || unit.name().equalsIgnoreCase(normalized)) {
                return unit;
            }
        }
        return PX;
    }

    @Override
    public String toString() {
        return displayName;
    }
}
