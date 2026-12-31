package com.lightoverlay;

import com.lightoverlay.command.LightOverlayCommand;
import com.lightoverlay.config.LightOverlayConfigManager;
import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Common (main) entrypoint.
 * Works cleanly on both client/singleplayer and dedicated multiplayer servers without referencing client classes.
 * Registration order:
 * 1. Load, migrate, validate, and back up JSON config
 * 2. Register OP-only /lightoverlay commands
 * 3. Log one-line initialization summary
 */
public final class LightOverlayMod implements ModInitializer {
	public static final String MOD_ID = "lightoverlay";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		// 1. Config first
		LightOverlayConfigManager.loadOrCreate();
		var cfg = LightOverlayConfigManager.get();

		// 2. Commands
		LightOverlayCommand.register();

		// 3. Startup summary
		LOGGER.info(
			"Light Level Overlay initialized (configVersion={}, enabled={}, mode={}, modifier={}, radiusH={}, radiusV={}, elevatedEdges={}).",
			cfg.configVersion,
			cfg.enabled,
			cfg.displayMode,
			cfg.toggleModifier,
			cfg.horizontalRadius,
			cfg.verticalRadius,
			cfg.showElevatedEdges
		);
	}
}
