package com.lightoverlay;

import com.lightoverlay.config.LightOverlayConfig;
import com.lightoverlay.config.LightOverlayConfigManager;
import net.fabricmc.api.DedicatedServerModInitializer;

/**
 * Dedicated server entrypoint.
 * Allows installing Light Level Overlay safely on multiplayer dedicated servers without loading any client classes.
 */
public final class LightOverlayServerMod implements DedicatedServerModInitializer {
	@Override
	public void onInitializeServer() {
		LightOverlayConfig cfg = LightOverlayConfigManager.get();
		LightOverlayMod.LOGGER.info(
			"Light Level Overlay dedicated server ready (configVersion={}, defaultMode={}, radiusH={}, radiusV={}, elevatedEdges={}).",
			cfg.configVersion,
			cfg.displayMode,
			cfg.horizontalRadius,
			cfg.verticalRadius,
			cfg.showElevatedEdges
		);
	}
}
