package com.lightoverlay.config;

/**
 * Ground overlay visualization mode.
 */
public enum DisplayMode {
	NUMBERS,
	SYMBOLS;

	public DisplayMode next() {
		return this == NUMBERS ? SYMBOLS : NUMBERS;
	}
}
