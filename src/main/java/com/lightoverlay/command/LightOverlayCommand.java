package com.lightoverlay.command;

import com.lightoverlay.LightOverlayMod;
import com.lightoverlay.config.LightOverlayConfig;
import com.lightoverlay.config.LightOverlayConfigManager;
import com.mojang.brigadier.CommandDispatcher;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.server.permissions.Permissions;

import java.util.Locale;

/**
 * Registers the /lightoverlay admin/status command with Minecraft 26+ permission checks.
 * - /lightoverlay (or /lightoverlay status): Displays active configuration (requires gamemaster permission).
 * - /lightoverlay reload: Reloads and re-validates lightoverlay.json from disk (requires gamemaster permission).
 */
public final class LightOverlayCommand {
	private LightOverlayCommand() {
	}

	public static void register() {
		CommandRegistrationCallback.EVENT.register(LightOverlayCommand::registerCommands);
	}

	public static boolean hasOperatorPermission(CommandSourceStack source) {
		return source != null && hasOperatorPermission(source.permissions());
	}

	public static boolean hasOperatorPermission(PermissionSet permissions) {
		return permissions != null && permissions.hasPermission(Permissions.COMMANDS_GAMEMASTER);
	}

	public static void registerCommands(
		CommandDispatcher<CommandSourceStack> dispatcher,
		CommandBuildContext registryAccess,
		Commands.CommandSelection environment
	) {
		if (dispatcher == null) {
			return;
		}
		dispatcher.register(
			Commands.literal("lightoverlay")
				.requires(Commands.hasPermission(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER)))
				.executes(ctx -> executeStatus(ctx.getSource()))
				.then(Commands.literal("status")
					.executes(ctx -> executeStatus(ctx.getSource())))
				.then(Commands.literal("reload")
					.executes(ctx -> executeReload(ctx.getSource())))
		);
		LightOverlayMod.LOGGER.info(
			"Registered OP-only /lightoverlay commands (status, reload; environment={}).",
			environment
		);
	}

	private static int executeStatus(CommandSourceStack source) {
		LightOverlayConfig cfg = LightOverlayConfigManager.get();

		source.sendSuccess(() -> Component.translatableWithFallback(
			"command.lightoverlay.header",
			"=== Light Level Overlay Config Status ==="
		), false);
		source.sendSuccess(() -> Component.translatableWithFallback(
			"command.lightoverlay.general",
			"Overlay: %s (Mode: %s, Toggle Modifier: %s, Elevated Edges: %s)",
			flagText(cfg.enabled),
			cfg.displayMode.name(),
			cfg.toggleModifier.getDisplayName(),
			flagText(cfg.showElevatedEdges)
		), false);
		source.sendSuccess(() -> Component.translatableWithFallback(
			"command.lightoverlay.range",
			"Range: Horizontal=%s blocks, Vertical=+/-%s blocks, Opacity=%s%%, Chunks/Tick=%s (v%s)",
			cfg.horizontalRadius,
			cfg.verticalRadius,
			String.format(Locale.ROOT, "%.0f", cfg.overlayOpacity * 100.0F),
			cfg.maxChunksPerTick,
			cfg.configVersion
		), false);

		return 1;
	}

	private static int executeReload(CommandSourceStack source) {
		boolean ok = LightOverlayConfigManager.reload();
		if (ok) {
			source.sendSuccess(
				() -> Component.translatableWithFallback(
					"command.lightoverlay.reloaded",
					"Light Level Overlay configuration reloaded from %s.",
					LightOverlayConfigManager.getConfigPath().toString()
				),
				true
			);
			return 1;
		}
		source.sendFailure(Component.translatableWithFallback(
			"command.lightoverlay.reload_failed",
			"Failed to reload configuration; keeping validated fallback values."
		));
		return 0;
	}

	private static Component flagText(boolean value) {
		return value
			? Component.translatableWithFallback("command.lightoverlay.enabled", "ON")
			: Component.translatableWithFallback("command.lightoverlay.disabled", "OFF");
	}
}
