package com.lightoverlay.client.ui;

import com.lightoverlay.client.LightOverlayClientMod;
import com.lightoverlay.client.cache.LightOverlayChunkCache;
import com.lightoverlay.config.DisplayMode;
import com.lightoverlay.config.LightOverlayConfig;
import com.lightoverlay.config.LightOverlayConfigManager;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Self-contained Mod Menu configuration screen built exclusively on cross-version vanilla widgets
 * (no extra Cloth Config dependency; binary-compatible across MC 26.3 and 26.4.1+).
 */
public final class LightOverlayConfigScreen extends Screen {
	private final Screen parent;
	private LightOverlayConfig draft;

	private Button enabledButton;
	private Button modeButton;
	private Button elevatedEdgesButton;
	private Button modifierButton;
	private StringWidget shortcutHint;

	public LightOverlayConfigScreen(Screen parent) {
		super(Component.translatableWithFallback("screen.lightoverlay.title", "Light Level Overlay Settings"));
		this.parent = parent;
		this.draft = LightOverlayConfigManager.get().copy();
	}

	@Override
	protected void init() {
		int centerX = this.width / 2;
		int colW = 240;
		int leftX = centerX - (colW / 2);
		int y = 24;

		this.addRenderableWidget(new StringWidget(centerX - 150, y, 300, 14, this.title, this.font));
		y += 18;

		this.shortcutHint = new StringWidget(centerX - 160, y, 320, 12, buildShortcutHint(), this.font);
		this.addRenderableWidget(this.shortcutHint);
		y += 22;

		// 1. Overlay Enabled ON/OFF
		this.enabledButton = Button.builder(buildEnabledLabel(), btn -> {
			draft.enabled = !draft.enabled;
			btn.setMessage(buildEnabledLabel());
		}).bounds(leftX, y, colW, 20).build();
		this.addRenderableWidget(this.enabledButton);
		y += 24;

		// 2. Display Mode (Symbols O/X vs Numbers)
		this.modeButton = Button.builder(buildModeLabel(), btn -> {
			draft.displayMode = draft.displayMode.next();
			btn.setMessage(buildModeLabel());
		}).bounds(leftX, y, colW, 20).build();
		this.addRenderableWidget(this.modeButton);
		y += 24;

		// 3. Elevated Block Colored Edge Rims ON/OFF
		this.elevatedEdgesButton = Button.builder(buildElevatedEdgesLabel(), btn -> {
			draft.showElevatedEdges = !draft.showElevatedEdges;
			btn.setMessage(buildElevatedEdgesLabel());
		}).bounds(leftX, y, colW, 20).build();
		this.addRenderableWidget(this.elevatedEdgesButton);
		y += 24;

		// 4. Toggle Modifier Key (Alt / Ctrl / Shift / None)
		this.modifierButton = Button.builder(buildModifierLabel(), btn -> {
			draft.toggleModifier = draft.toggleModifier.next();
			btn.setMessage(buildModifierLabel());
			if (this.shortcutHint != null) {
				this.shortcutHint.setMessage(buildShortcutHint());
			}
		}).bounds(leftX, y, colW, 20).build();
		this.addRenderableWidget(this.modifierButton);
		y += 24;

		// 5. Horizontal Radius Slider (8..64)
		this.addRenderableWidget(new IntRangeSlider(
			leftX, y, colW, 20,
			LightOverlayConfig.MIN_HORIZONTAL_RADIUS,
			LightOverlayConfig.MAX_HORIZONTAL_RADIUS,
			draft.horizontalRadius,
			val -> draft.horizontalRadius = val,
			val -> Component.translatableWithFallback("screen.lightoverlay.horizontal_radius", "Horizontal Radius: %s blocks", val)
		));
		y += 24;

		// 6. Vertical Radius Slider (4..32)
		this.addRenderableWidget(new IntRangeSlider(
			leftX, y, colW, 20,
			LightOverlayConfig.MIN_VERTICAL_RADIUS,
			LightOverlayConfig.MAX_VERTICAL_RADIUS,
			draft.verticalRadius,
			val -> draft.verticalRadius = val,
			val -> Component.translatableWithFallback("screen.lightoverlay.vertical_radius", "Vertical Range: +/-%s blocks", val)
		));
		y += 24;

		// 7. Opacity Slider (25%..100%)
		this.addRenderableWidget(new IntRangeSlider(
			leftX, y, colW, 20,
			25,
			100,
			Math.round(draft.overlayOpacity * 100.0F),
			val -> draft.overlayOpacity = val / 100.0F,
			val -> Component.translatableWithFallback("screen.lightoverlay.opacity", "Overlay Opacity: %s%%", val)
		));
		y += 30;

		// Bottom row: Reset Defaults + Save & Close
		int halfW = (colW - 8) / 2;
		this.addRenderableWidget(Button.builder(
			Component.translatableWithFallback("screen.lightoverlay.reset", "Reset Defaults"),
			btn -> {
				this.draft = LightOverlayConfig.createDefault();
				this.rebuildWidgets();
			}
		).bounds(leftX, y, halfW, 20).build());

		this.addRenderableWidget(Button.builder(
			Component.translatableWithFallback("screen.lightoverlay.done", "Save & Close"),
			btn -> saveAndClose()
		).bounds(leftX + halfW + 8, y, halfW, 20).build());
	}

	private void saveAndClose() {
		LightOverlayConfigManager.applyAndSave(draft);
		if (LightOverlayConfigManager.get().enabled) {
			LightOverlayChunkCache.markAllDirty();
		} else {
			LightOverlayChunkCache.clearAll();
		}
		if (this.minecraft != null) {
			this.minecraft.gui.setScreen(this.parent);
		}
	}

	@Override
	public void onClose() {
		saveAndClose();
	}

	private Component buildShortcutHint() {
		return Component.translatableWithFallback(
			"screen.lightoverlay.shortcut_hint",
			"Toggle Keybind: %s (change key in Controls)",
			LightOverlayClientMod.describeToggleShortcut(draft.toggleModifier)
		);
	}

	private Component buildEnabledLabel() {
		Component state = draft.enabled
			? Component.translatableWithFallback("command.lightoverlay.enabled", "ON")
			: Component.translatableWithFallback("command.lightoverlay.disabled", "OFF");
		return Component.translatableWithFallback("screen.lightoverlay.enabled", "Overlay: %s", state);
	}

	private Component buildModeLabel() {
		Component modeName = draft.displayMode == DisplayMode.NUMBERS
			? Component.translatableWithFallback("lightoverlay.mode.numbers", "Numbers (0-15)")
			: Component.translatableWithFallback("lightoverlay.mode.symbols", "Spawn Safety (O / X)");
		return Component.translatableWithFallback("screen.lightoverlay.mode", "Display Mode: %s", modeName);
	}

	private Component buildElevatedEdgesLabel() {
		Component state = draft.showElevatedEdges
			? Component.translatableWithFallback("command.lightoverlay.enabled", "ON")
			: Component.translatableWithFallback("command.lightoverlay.disabled", "OFF");
		return Component.translatableWithFallback("screen.lightoverlay.elevated_edges", "Elevated Block Edge Rim: %s", state);
	}

	private Component buildModifierLabel() {
		return Component.translatableWithFallback(
			"screen.lightoverlay.modifier",
			"Toggle Modifier Key: %s",
			draft.toggleModifier.getDisplayName()
		);
	}

	private static final class IntRangeSlider extends AbstractSliderButton {
		private final int min;
		private final int max;
		private final java.util.function.IntConsumer setter;
		private final java.util.function.IntFunction<Component> labelFactory;
		private int currentValue;

		IntRangeSlider(
			int x,
			int y,
			int width,
			int height,
			int min,
			int max,
			int initialValue,
			java.util.function.IntConsumer setter,
			java.util.function.IntFunction<Component> labelFactory
		) {
			super(x, y, width, height, labelFactory.apply(initialValue), toRatio(initialValue, min, max));
			this.min = min;
			this.max = max;
			this.setter = setter;
			this.labelFactory = labelFactory;
			this.currentValue = Math.max(min, Math.min(max, initialValue));
			updateMessage();
		}

		private static double toRatio(int val, int min, int max) {
			if (max <= min) {
				return 0.0;
			}
			int clamped = Math.max(min, Math.min(max, val));
			return (double) (clamped - min) / (double) (max - min);
		}

		@Override
		protected void updateMessage() {
			this.setMessage(labelFactory.apply(currentValue));
		}

		@Override
		protected void applyValue() {
			this.currentValue = min + (int) Math.round(this.value * (max - min));
			setter.accept(this.currentValue);
			updateMessage();
		}
	}
}
