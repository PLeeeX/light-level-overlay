package com.lightoverlay.config;

/**
 * Required keyboard modifier paired with the toggle keybind (default: Alt + L).
 * Bit masks follow standard GLFW modifier constants.
 */
public enum ModifierKey {
	ALT(0x0004, "Alt"),
	CTRL(0x0002, "Ctrl"),
	SHIFT(0x0001, "Shift"),
	NONE(0x0000, "None");

	private static final int RELEVANT_MASK = 0x0001 | 0x0002 | 0x0004; // SHIFT | CTRL | ALT

	private final int glfwBit;
	private final String displayName;

	ModifierKey(int glfwBit, String displayName) {
		this.glfwBit = glfwBit;
		this.displayName = displayName;
	}

	public int getGlfwBit() {
		return glfwBit;
	}

	public String getDisplayName() {
		return displayName;
	}

	/**
	 * Checks whether the GLFW modifier bitmask matches this modifier requirement exactly
	 * across Shift/Ctrl/Alt bits (ignoring CapsLock/NumLock bits).
	 */
	public boolean matches(int glfwModifiers) {
		int active = glfwModifiers & RELEVANT_MASK;
		return active == glfwBit;
	}

	public ModifierKey next() {
		ModifierKey[] values = values();
		return values[(ordinal() + 1) % values.length];
	}
}
