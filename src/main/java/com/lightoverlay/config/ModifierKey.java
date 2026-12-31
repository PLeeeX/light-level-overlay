package com.lightoverlay.config;

/**
 * Required keyboard modifier paired with the toggle keybind (default: Alt + L).
 * Bit masks match Minecraft 26.3+ SDL3 / {@code InputConstants} modifier flags:
 * - {@code MOD_SHIFT   = 0x0003} (Left Shift 0x0001 | Right Shift 0x0002)
 * - {@code MOD_CONTROL = 0x00C0} (Left Ctrl  0x0040 | Right Ctrl  0x0080)
 * - {@code MOD_ALT     = 0x0300} (Left Alt   0x0100 | Right Alt   0x0200)
 */
public enum ModifierKey {
	ALT(0x0300, "Alt"),
	CTRL(0x00C0, "Ctrl"),
	SHIFT(0x0003, "Shift"),
	NONE(0x0000, "None");

	public static final int SDL_MOD_SHIFT = 0x0003;
	public static final int SDL_MOD_CONTROL = 0x00C0;
	public static final int SDL_MOD_ALT = 0x0300;

	private final int sdlMask;
	private final String displayName;

	ModifierKey(int sdlMask, String displayName) {
		this.sdlMask = sdlMask;
		this.displayName = displayName;
	}

	public int getModifierMask() {
		return sdlMask;
	}

	public String getDisplayName() {
		return displayName;
	}

	/**
	 * Matches active Shift/Ctrl/Alt booleans (e.g. from {@code KeyEvent.hasShiftDown()} etc.).
	 * Requires the selected modifier (either left or right key) and rejects extra conflicting modifiers.
	 */
	public boolean matches(boolean hasShift, boolean hasControl, boolean hasAlt) {
		return switch (this) {
			case ALT -> hasAlt && !hasControl && !hasShift;
			case CTRL -> hasControl && !hasAlt && !hasShift;
			case SHIFT -> hasShift && !hasAlt && !hasControl;
			case NONE -> !hasAlt && !hasControl && !hasShift;
		};
	}

	/**
	 * Checks whether the MC 26.3+ SDL3 modifier bitmask matches this modifier requirement
	 * (accepting either Left or Right key, ignoring CapsLock/NumLock bits).
	 */
	public boolean matches(int sdlModifiers) {
		boolean hasShift = (sdlModifiers & SDL_MOD_SHIFT) != 0;
		boolean hasControl = (sdlModifiers & SDL_MOD_CONTROL) != 0;
		boolean hasAlt = (sdlModifiers & SDL_MOD_ALT) != 0;
		return matches(hasShift, hasControl, hasAlt);
	}

	public ModifierKey next() {
		ModifierKey[] values = values();
		return values[(ordinal() + 1) % values.length];
	}
}
