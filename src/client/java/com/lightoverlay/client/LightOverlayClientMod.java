package com.lightoverlay.client;

import com.lightoverlay.LightOverlayMod;
import com.lightoverlay.client.cache.LightOverlayChunkCache;
import com.lightoverlay.client.render.LightOverlayRenderer;
import com.lightoverlay.config.DisplayMode;
import com.lightoverlay.config.LightOverlayConfig;
import com.lightoverlay.config.LightOverlayConfigManager;
import com.lightoverlay.config.ModifierKey;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Strictly isolated client entrypoint (in src/client source set).
 * Registers the toggle keybind (default Alt+L), chunk cache lifecycle hooks, and world overlay renderer.
 */
public final class LightOverlayClientMod implements ClientModInitializer {
	public static final KeyMapping.Category KEY_CATEGORY = KeyMapping.Category.register(
		Identifier.fromNamespaceAndPath(LightOverlayMod.MOD_ID, "category")
	);

	public static KeyMapping toggleKey;
	private static boolean toggleKeyHeld = false;

	@Override
	public void onInitializeClient() {
		toggleKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
			"key.lightoverlay.toggle",
			InputConstants.KEY_L,
			KEY_CATEGORY
		));

		ClientTickEvents.END_CLIENT_TICK.register(LightOverlayChunkCache::onClientTick);
		ClientChunkEvents.CHUNK_LOAD.register((level, chunk) -> LightOverlayChunkCache.onChunkLoad(chunk.getPos()));
		ClientChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> LightOverlayChunkCache.onChunkUnload(chunk.getPos()));
		ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((mc, level) -> LightOverlayChunkCache.clearAll());

		LightOverlayRenderer.register();

		LightOverlayConfig cfg = LightOverlayConfigManager.get();
		LightOverlayMod.LOGGER.info(
			"Light Level Overlay client initialized (toggle={}+{}, mode={}, radiusH={}, radiusV={}, elevatedEdges={}).",
			cfg.toggleModifier.getDisplayName(),
			"L",
			cfg.displayMode,
			cfg.horizontalRadius,
			cfg.verticalRadius,
			cfg.showElevatedEdges
		);
	}

	/**
	 * Handles raw keyboard press before vanilla key processing so Alt+L (or configured modifier+key)
	 * toggles the overlay cleanly without triggering vanilla Advancements (L).
	 * Uses vanilla {@link KeyMapping#matches(KeyEvent)} and MC 26.3+ SDL3 {@code KeyEvent.has*Down()}
	 * helpers for full cross-version compatibility across 26.3 and 26.4.1+.
	 * Returns true if consumed.
	 */
	public static boolean onRawKeyPress(int action, KeyEvent event) {
		if (event == null || toggleKey == null) {
			return false;
		}
		if (!toggleKey.matches(event)) {
			return false;
		}
		if (action == InputConstants.RELEASE) {
			toggleKeyHeld = false;
			return false;
		}
		if (action != InputConstants.PRESS) {
			return false;
		}

		Minecraft mc = Minecraft.getInstance();
		if (mc == null || mc.level == null || mc.player == null || mc.gui.screen() != null) {
			return false;
		}

		LightOverlayConfig cfg = LightOverlayConfigManager.get();
		if (!cfg.toggleModifier.matches(event.hasShiftDown(), event.hasControlDown(), event.hasAltDown())) {
			return false;
		}

		// Suppress OS key-repeat events while the shortcut is held down
		if (toggleKeyHeld) {
			return true;
		}
		toggleKeyHeld = true;

		LightOverlayConfig updated = cfg.copy();
		updated.enabled = !updated.enabled;
		LightOverlayConfigManager.applyAndSave(updated);

		if (updated.enabled) {
			LightOverlayChunkCache.markAllDirty();
		} else {
			LightOverlayChunkCache.clearAll();
		}

		Component modeLabel = updated.displayMode == DisplayMode.NUMBERS
			? Component.translatableWithFallback("lightoverlay.mode.numbers", "Numbers (0-15)")
			: Component.translatableWithFallback("lightoverlay.mode.symbols", "Spawn Safety (○ / ×)");
		Component statusMsg = updated.enabled
			? Component.translatableWithFallback("message.lightoverlay.toggled_on", "Light Level Overlay: ON (%s)", modeLabel)
			: Component.translatableWithFallback("message.lightoverlay.toggled_off", "Light Level Overlay: OFF");
		mc.player.sendOverlayMessage(statusMsg);
		return true;
	}

	public static String describeToggleShortcut(ModifierKey modifier) {
		String keyName = "L";
		if (toggleKey != null) {
			InputConstants.Key bound = KeyMappingHelper.getBoundKeyOf(toggleKey);
			if (bound != null) {
				keyName = bound.getDisplayName().getString();
			}
		}
		if (modifier == null || modifier == ModifierKey.NONE) {
			return keyName;
		}
		return modifier.getDisplayName() + " + " + keyName;
	}
}
