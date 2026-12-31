package com.lightoverlay.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.lightoverlay.LightOverlayMod;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Loads, validates, migrates, saves, and reloads {@link LightOverlayConfig} as JSON
 * with a validated {@code lightoverlay.json.bak} backup and atomic writes.
 */
public final class LightOverlayConfigManager {
	private static final Gson GSON = new GsonBuilder()
		.setPrettyPrinting()
		.disableHtmlEscaping()
		.create();

	private static final String CONFIG_FILE_NAME = "lightoverlay.json";
	private static final String BACKUP_FILE_NAME = "lightoverlay.json.bak";

	private static volatile LightOverlayConfig current = LightOverlayConfig.createDefault();
	private static volatile Path configPath;
	private static volatile boolean lastValidationPassed = true;
	private static volatile String lastValidationMessage = "OK";
	private static volatile int rejectedOperationCount = 0;

	public record DiagnosticState(
		boolean lastValidationPassed,
		String lastValidationMessage,
		boolean backupFileExists,
		int rejectedOperationCount
	) {
	}

	private LightOverlayConfigManager() {
	}

	public static Path getConfigPath() {
		Path path = configPath;
		if (path == null) {
			path = FabricLoader.getInstance().getConfigDir().resolve(CONFIG_FILE_NAME);
			configPath = path;
		}
		return path;
	}

	public static Path getBackupPath() {
		return getBackupPath(getConfigPath());
	}

	public static Path getBackupPath(Path cfgPath) {
		Path parent = cfgPath.getParent();
		return parent == null ? Path.of(BACKUP_FILE_NAME) : parent.resolve(BACKUP_FILE_NAME);
	}

	public static LightOverlayConfig get() {
		return current;
	}

	public static DiagnosticState getDiagnosticState() {
		return getDiagnosticState(getConfigPath());
	}

	public static DiagnosticState getDiagnosticState(Path cfgPath) {
		return new DiagnosticState(
			lastValidationPassed,
			lastValidationMessage,
			Files.exists(getBackupPath(cfgPath)),
			rejectedOperationCount
		);
	}

	public static synchronized boolean loadOrCreate() {
		return loadOrCreate(getConfigPath());
	}

	public static synchronized boolean loadOrCreate(Path path) {
		if (!Files.exists(path)) {
			LightOverlayConfig defaults = LightOverlayConfig.createDefault();
			current = defaults;
			writeConfigAndBackup(path, defaults);
			lastValidationPassed = true;
			lastValidationMessage = "Created default config";
			LightOverlayMod.LOGGER.info(
				"Created default Light Level Overlay config at {} (configVersion={}).",
				path,
				defaults.configVersion
			);
			return true;
		}

		ParseOutcome primary = parseAndMigrate(path);
		if (primary.success()) {
			current = primary.config();
			writeConfigAndBackup(path, primary.config());
			lastValidationPassed = true;
			lastValidationMessage = primary.migrated()
				? "Migrated legacy config to v" + LightOverlayConfig.CURRENT_CONFIG_VERSION
				: "Loaded valid config";
			if (primary.migrated()) {
				LightOverlayMod.LOGGER.info(
					"Migrated legacy lightoverlay config (v{} -> v{}) at {} and updated validated backup.",
					primary.previousVersion(),
					LightOverlayConfig.CURRENT_CONFIG_VERSION,
					path
				);
			} else {
				LightOverlayMod.LOGGER.info(
					"Loaded Light Level Overlay config from {} (configVersion={}).",
					path,
					primary.config().configVersion
				);
			}
			return true;
		}

		rejectedOperationCount++;
		Path backup = getBackupPath(path);
		if (Files.exists(backup)) {
			ParseOutcome backupOutcome = parseAndMigrate(backup);
			if (backupOutcome.success()) {
				current = backupOutcome.config();
				lastValidationPassed = true;
				lastValidationMessage = "Recovered from validated backup after invalid config: " + primary.error();
				LightOverlayMod.LOGGER.warn("{}", lastValidationMessage);
				return true;
			}
		}

		lastValidationPassed = false;
		lastValidationMessage = primary.error();
		LightOverlayMod.LOGGER.error(
			"Failed to load config from {} ({}); keeping validated fallback.",
			path,
			primary.error()
		);
		if (current == null) {
			current = LightOverlayConfig.createDefault();
		} else {
			current.validateAndSanitize();
		}
		return false;
	}

	/**
	 * Applies and atomically persists updated settings (used by Mod Menu config screen and keybind toggle).
	 */
	public static synchronized void applyAndSave(LightOverlayConfig updated) {
		applyAndSave(getConfigPath(), updated);
	}

	public static synchronized void applyAndSave(Path path, LightOverlayConfig updated) {
		LightOverlayConfig sanitized = (updated == null) ? LightOverlayConfig.createDefault() : updated.copy();
		sanitized.configVersion = LightOverlayConfig.CURRENT_CONFIG_VERSION;
		sanitized.validateAndSanitize();
		current = sanitized;
		writeConfigAndBackup(path, sanitized);
		lastValidationPassed = true;
		lastValidationMessage = "Saved config";
	}

	public static synchronized boolean reload() {
		return reload(getConfigPath());
	}

	public static synchronized boolean reload(Path path) {
		if (!Files.exists(path)) {
			return loadOrCreate(path);
		}
		ParseOutcome outcome = parseAndMigrate(path);
		if (!outcome.success()) {
			rejectedOperationCount++;
			lastValidationPassed = false;
			lastValidationMessage = outcome.error();
			LightOverlayMod.LOGGER.warn(
				"Rejected lightoverlay config reload from {} ({}); previous valid config and backup retained.",
				path,
				outcome.error()
			);
			return false;
		}
		current = outcome.config();
		writeConfigAndBackup(path, outcome.config());
		lastValidationPassed = true;
		lastValidationMessage = outcome.migrated()
			? "Reloaded and migrated config to v" + LightOverlayConfig.CURRENT_CONFIG_VERSION
			: "Reloaded valid config";
		return true;
	}

	private record ParseOutcome(
		boolean success,
		LightOverlayConfig config,
		boolean migrated,
		int previousVersion,
		String error
	) {
	}

	private static ParseOutcome parseAndMigrate(Path path) {
		try {
			String raw = Files.readString(path, StandardCharsets.UTF_8);
			if (raw == null || raw.isBlank()) {
				return new ParseOutcome(false, null, false, 0, "Config file is empty");
			}
			JsonElement element = JsonParser.parseString(raw);
			if (element == null || !element.isJsonObject()) {
				return new ParseOutcome(false, null, false, 0, "Config root must be a JSON object");
			}
			JsonObject obj = element.getAsJsonObject();
			int previousVersion = 0;
			if (obj.has("configVersion")
				&& obj.get("configVersion").isJsonPrimitive()
				&& obj.get("configVersion").getAsJsonPrimitive().isNumber()) {
				previousVersion = obj.get("configVersion").getAsInt();
			}

			LightOverlayConfig parsed = GSON.fromJson(obj, LightOverlayConfig.class);
			if (parsed == null) {
				return new ParseOutcome(false, null, false, previousVersion, "Deserialized config was null");
			}

			boolean migrated = previousVersion < LightOverlayConfig.CURRENT_CONFIG_VERSION;
			parsed.configVersion = LightOverlayConfig.CURRENT_CONFIG_VERSION;
			parsed.validateAndSanitize();
			return new ParseOutcome(true, parsed, migrated, previousVersion, null);
		} catch (IOException | JsonParseException | IllegalStateException ex) {
			return new ParseOutcome(
				false,
				null,
				false,
				0,
				ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName()
			);
		}
	}

	private static void writeConfigAndBackup(Path path, LightOverlayConfig config) {
		writeAtomic(path, config);
		writeAtomic(getBackupPath(path), config);
	}

	private static void writeAtomic(Path target, LightOverlayConfig config) {
		try {
			Path parent = target.getParent();
			if (parent != null) {
				Files.createDirectories(parent);
			}
			Path tempFile = target.resolveSibling(target.getFileName().toString() + ".tmp");
			try (Writer writer = Files.newBufferedWriter(tempFile, StandardCharsets.UTF_8)) {
				GSON.toJson(config, writer);
			}
			try {
				Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException ignored) {
				Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException ex) {
			LightOverlayMod.LOGGER.error("Failed to write Light Level Overlay config file {}", target, ex);
		}
	}
}
