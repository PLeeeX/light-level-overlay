package com.lightoverlay.config;

/**
 * Versioned JSON configuration for Light Level Overlay.
 * Stored at {@code config/lightoverlay.json} with validated backup {@code config/lightoverlay.json.bak}.
 */
public final class LightOverlayConfig {
	public static final int CURRENT_CONFIG_VERSION = 1;

	public static final int MIN_HORIZONTAL_RADIUS = 8;
	public static final int MAX_HORIZONTAL_RADIUS = 64;
	public static final int DEFAULT_HORIZONTAL_RADIUS = 64;

	public static final int MIN_VERTICAL_RADIUS = 4;
	public static final int MAX_VERTICAL_RADIUS = 32;
	public static final int DEFAULT_VERTICAL_RADIUS = 32;

	public static final float MIN_OPACITY = 0.25F;
	public static final float MAX_OPACITY = 1.00F;
	public static final float DEFAULT_OPACITY = 0.90F;

	public static final int MIN_CHUNKS_PER_TICK = 1;
	public static final int MAX_CHUNKS_PER_TICK = 32;
	public static final int DEFAULT_CHUNKS_PER_TICK = 6;

	public int configVersion = CURRENT_CONFIG_VERSION;
	public boolean enabled = false;
	public DisplayMode displayMode = DisplayMode.SYMBOLS;
	public ModifierKey toggleModifier = ModifierKey.ALT;
	public int horizontalRadius = DEFAULT_HORIZONTAL_RADIUS;
	public int verticalRadius = DEFAULT_VERTICAL_RADIUS;
	public boolean showElevatedEdges = true;
	public float overlayOpacity = DEFAULT_OPACITY;
	public int maxChunksPerTick = DEFAULT_CHUNKS_PER_TICK;

	public static LightOverlayConfig createDefault() {
		LightOverlayConfig cfg = new LightOverlayConfig();
		cfg.validateAndSanitize();
		return cfg;
	}

	public LightOverlayConfig copy() {
		LightOverlayConfig c = new LightOverlayConfig();
		c.configVersion = this.configVersion;
		c.enabled = this.enabled;
		c.displayMode = this.displayMode;
		c.toggleModifier = this.toggleModifier;
		c.horizontalRadius = this.horizontalRadius;
		c.verticalRadius = this.verticalRadius;
		c.showElevatedEdges = this.showElevatedEdges;
		c.overlayOpacity = this.overlayOpacity;
		c.maxChunksPerTick = this.maxChunksPerTick;
		c.validateAndSanitize();
		return c;
	}

	public void validateAndSanitize() {
		if (configVersion < CURRENT_CONFIG_VERSION) {
			configVersion = CURRENT_CONFIG_VERSION;
		}
		if (displayMode == null) {
			displayMode = DisplayMode.SYMBOLS;
		}
		if (toggleModifier == null) {
			toggleModifier = ModifierKey.ALT;
		}
		horizontalRadius = clampInt(horizontalRadius, MIN_HORIZONTAL_RADIUS, MAX_HORIZONTAL_RADIUS);
		verticalRadius = clampInt(verticalRadius, MIN_VERTICAL_RADIUS, MAX_VERTICAL_RADIUS);
		if (Float.isNaN(overlayOpacity) || Float.isInfinite(overlayOpacity)) {
			overlayOpacity = DEFAULT_OPACITY;
		} else {
			overlayOpacity = Math.max(MIN_OPACITY, Math.min(MAX_OPACITY, overlayOpacity));
		}
		maxChunksPerTick = clampInt(maxChunksPerTick, MIN_CHUNKS_PER_TICK, MAX_CHUNKS_PER_TICK);
	}

	private static int clampInt(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}
}
