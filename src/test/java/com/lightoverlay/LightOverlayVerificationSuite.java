package com.lightoverlay;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lightoverlay.command.LightOverlayCommand;
import com.lightoverlay.config.DisplayMode;
import com.lightoverlay.config.LightOverlayConfig;
import com.lightoverlay.config.LightOverlayConfigManager;
import com.lightoverlay.config.ModifierKey;
import com.lightoverlay.core.LightSpawnRules;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.CommandNode;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.permissions.PermissionProviderCheck;
import net.minecraft.server.permissions.PermissionSet;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Automated verification suite executed during Gradle `check` / `build`.
 */
public final class LightOverlayVerificationSuite {
	private static int passed = 0;

	public static void main(String[] args) throws Exception {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();

		testDefaultConfigAndSanitization();
		testConfigManagerFileLifecycle();
		testLightClassificationMc263Rules();
		testBitPackingAndExposedEdges();
		testModifierKeyMatching();
		testCommandRegistrationAndPermissions();
		testLanguageKeyParity();
		testOverlayAtlasExists();
		testMinecraftVersionRangePredicate();
		System.out.println("[LightOverlayVerificationSuite] ALL " + passed + " ASSERTIONS PASSED.");
	}

	private static void testDefaultConfigAndSanitization() {
		LightOverlayConfig defaults = LightOverlayConfig.createDefault();
		assertEquals(LightOverlayConfig.CURRENT_CONFIG_VERSION, defaults.configVersion, "configVersion default 1");
		assertFalse(defaults.enabled, "enabled default false");
		assertEquals(DisplayMode.SYMBOLS, defaults.displayMode, "displayMode default SYMBOLS");
		assertEquals(ModifierKey.ALT, defaults.toggleModifier, "toggleModifier default ALT (Alt+L)");
		assertEquals(64, defaults.horizontalRadius, "horizontalRadius default 64");
		assertEquals(32, defaults.verticalRadius, "verticalRadius default 32");
		assertTrue(defaults.showElevatedEdges, "showElevatedEdges default true");
		assertEquals(6, defaults.maxChunksPerTick, "maxChunksPerTick default 6");

		LightOverlayConfig extreme = new LightOverlayConfig();
		extreme.configVersion = 0;
		extreme.displayMode = null;
		extreme.toggleModifier = null;
		extreme.horizontalRadius = 500;
		extreme.verticalRadius = -10;
		extreme.overlayOpacity = Float.NaN;
		extreme.maxChunksPerTick = 999;
		extreme.validateAndSanitize();

		assertEquals(1, extreme.configVersion, "configVersion normalized to 1");
		assertEquals(DisplayMode.SYMBOLS, extreme.displayMode, "null displayMode defaults to SYMBOLS");
		assertEquals(ModifierKey.ALT, extreme.toggleModifier, "null toggleModifier defaults to ALT");
		assertEquals(64, extreme.horizontalRadius, "horizontalRadius clamped to 64");
		assertEquals(4, extreme.verticalRadius, "verticalRadius clamped to 4");
		assertEquals(LightOverlayConfig.DEFAULT_OPACITY, extreme.overlayOpacity, "NaN opacity reset to default");
		assertEquals(32, extreme.maxChunksPerTick, "maxChunksPerTick clamped to 32");
	}

	private static void testConfigManagerFileLifecycle() throws Exception {
		Path tempDir = Files.createTempDirectory("lightoverlay-verify-");
		Path cfgPath = tempDir.resolve("lightoverlay.json");
		Path bakPath = LightOverlayConfigManager.getBackupPath(cfgPath);

		try {
			assertTrue(LightOverlayConfigManager.loadOrCreate(cfgPath), "Initial default config creation succeeds");
			assertTrue(Files.exists(cfgPath), "lightoverlay.json created");
			assertTrue(Files.exists(bakPath), "lightoverlay.json.bak created");

			// Mod Menu / runtime save test
			LightOverlayConfig updated = LightOverlayConfigManager.get().copy();
			updated.enabled = true;
			updated.displayMode = DisplayMode.NUMBERS;
			updated.toggleModifier = ModifierKey.CTRL;
			updated.horizontalRadius = 48;
			updated.verticalRadius = 24;
			LightOverlayConfigManager.applyAndSave(cfgPath, updated);
			assertTrue(LightOverlayConfigManager.get().enabled, "Saved enabled=true");
			assertEquals(DisplayMode.NUMBERS, LightOverlayConfigManager.get().displayMode, "Saved mode=NUMBERS");
			assertEquals(ModifierKey.CTRL, LightOverlayConfigManager.get().toggleModifier, "Saved modifier=CTRL");

			// Legacy config without configVersion migrates cleanly
			String legacyJson = """
				{
				  "enabled": true,
				  "displayMode": "SYMBOLS",
				  "toggleModifier": "ALT",
				  "horizontalRadius": 64,
				  "verticalRadius": 32,
				  "showElevatedEdges": true
				}
				""";
			Files.writeString(cfgPath, legacyJson, StandardCharsets.UTF_8);
			assertTrue(LightOverlayConfigManager.reload(cfgPath), "Legacy config migrates cleanly");
			assertEquals(1, LightOverlayConfigManager.get().configVersion, "Migrated configVersion == 1");
			assertEquals(DisplayMode.SYMBOLS, LightOverlayConfigManager.get().displayMode, "Migrated mode == SYMBOLS");

			JsonObject persistedMain = JsonParser.parseString(Files.readString(cfgPath, StandardCharsets.UTF_8)).getAsJsonObject();
			JsonObject persistedBak = JsonParser.parseString(Files.readString(bakPath, StandardCharsets.UTF_8)).getAsJsonObject();
			assertEquals(1, persistedMain.get("configVersion").getAsInt(), "Persisted main has configVersion=1");
			assertEquals(1, persistedBak.get("configVersion").getAsInt(), "Persisted backup has configVersion=1");

			// Corrupt live reload rejected without losing active config or backup
			Files.writeString(cfgPath, "{ broken", StandardCharsets.UTF_8);
			assertFalse(LightOverlayConfigManager.reload(cfgPath), "Corrupt JSON reload rejected");
			assertEquals(64, LightOverlayConfigManager.get().horizontalRadius, "Active config retained after corrupt reload");
			assertTrue(Files.exists(bakPath), "Validated backup intact");

			// Corrupt startup recovers from .bak
			assertTrue(LightOverlayConfigManager.loadOrCreate(cfgPath), "Startup recovers from validated .bak");
			assertEquals(DisplayMode.SYMBOLS, LightOverlayConfigManager.get().displayMode, "Recovered SYMBOLS from .bak");
		} finally {
			Files.deleteIfExists(cfgPath);
			Files.deleteIfExists(bakPath);
			Files.deleteIfExists(tempDir.resolve("lightoverlay.json.tmp"));
			Files.deleteIfExists(tempDir.resolve("lightoverlay.json.bak.tmp"));
			Files.deleteIfExists(tempDir);
		}
	}

	private static void testLightClassificationMc263Rules() {
		// Overworld: blockLightLimit=0, hasSkyLight=true
		assertEquals(
			LightSpawnRules.SpawnSafety.ALWAYS_SPAWNABLE,
			LightSpawnRules.classifyLight(0, 0, 0, true),
			"Overworld block=0, sky=0 -> ALWAYS_SPAWNABLE (red X)"
		);
		assertEquals(
			LightSpawnRules.SpawnSafety.NIGHT_SPAWNABLE,
			LightSpawnRules.classifyLight(0, 15, 0, true),
			"Overworld block=0, sky=15 -> NIGHT_SPAWNABLE (yellow X)"
		);
		assertEquals(
			LightSpawnRules.SpawnSafety.NIGHT_SPAWNABLE,
			LightSpawnRules.classifyLight(0, 1, 0, true),
			"Overworld block=0, sky=1 -> NIGHT_SPAWNABLE (yellow X)"
		);
		for (int bl = 1; bl <= 15; bl++) {
			assertEquals(
				LightSpawnRules.SpawnSafety.SAFE,
				LightSpawnRules.classifyLight(bl, 0, 0, true),
				"Overworld block=" + bl + " -> SAFE (green O)"
			);
		}

		// Nether: blockLightLimit=11, hasSkyLight=false
		assertEquals(
			LightSpawnRules.SpawnSafety.ALWAYS_SPAWNABLE,
			LightSpawnRules.classifyLight(11, 0, 11, false),
			"Nether block=11 -> ALWAYS_SPAWNABLE"
		);
		assertEquals(
			LightSpawnRules.SpawnSafety.SAFE,
			LightSpawnRules.classifyLight(12, 0, 11, false),
			"Nether block=12 -> SAFE"
		);

		// End: blockLightLimit=0, hasSkyLight=false
		assertEquals(
			LightSpawnRules.SpawnSafety.ALWAYS_SPAWNABLE,
			LightSpawnRules.classifyLight(0, 0, 0, false),
			"End block=0 -> ALWAYS_SPAWNABLE"
		);
		assertEquals(
			LightSpawnRules.SpawnSafety.SAFE,
			LightSpawnRules.classifyLight(1, 0, 0, false),
			"End block=1 -> SAFE"
		);
	}

	private static void testBitPackingAndExposedEdges() {
		int[] testYs = { -64, 0, 64, 319, -512, 1024 };
		for (int y : testYs) {
			long packed = LightSpawnRules.packEntry(
				13,
				y,
				7,
				14,
				LightSpawnRules.SpawnSafety.NIGHT_SPAWNABLE,
				LightSpawnRules.EDGE_NORTH | LightSpawnRules.EDGE_EAST
			);
			assertEquals(13, LightSpawnRules.unpackLocalX(packed), "localX round-trip for y=" + y);
			assertEquals(7, LightSpawnRules.unpackLocalZ(packed), "localZ round-trip for y=" + y);
			assertEquals(y, LightSpawnRules.unpackY(packed), "Y round-trip for y=" + y);
			assertEquals(14, LightSpawnRules.unpackBlockLight(packed), "blockLight round-trip for y=" + y);
			assertEquals(LightSpawnRules.SpawnSafety.NIGHT_SPAWNABLE, LightSpawnRules.unpackSafety(packed), "safety round-trip");
			assertEquals(LightSpawnRules.EDGE_NORTH | LightSpawnRules.EDGE_EAST, LightSpawnRules.unpackExposedEdges(packed), "exposed edges round-trip");
		}
	}

	private static void testModifierKeyMatching() {
		// SDL3 modifier bitmasks used by MC 26.3+ InputConstants:
		// LSHIFT=0x0001, RSHIFT=0x0002, LCTRL=0x0040, RCTRL=0x0080, LALT=0x0100, RALT=0x0200, NUMLOCK=0x1000, CAPSLOCK=0x2000
		assertTrue(ModifierKey.ALT.matches(0x0100), "Alt matches Left Alt (SDL 0x0100)");
		assertTrue(ModifierKey.ALT.matches(0x0200), "Alt matches Right Alt (SDL 0x0200)");
		assertTrue(ModifierKey.ALT.matches(0x0300), "Alt matches both Alt keys (SDL 0x0300)");
		assertTrue(ModifierKey.ALT.matches(0x0100 | 0x2000 | 0x1000), "Alt matches even with CapsLock & NumLock active");
		assertFalse(ModifierKey.ALT.matches(0x0000), "Plain L does not trigger Alt+L");
		assertFalse(ModifierKey.ALT.matches(0x0001 | 0x0100), "Shift+Alt does not trigger Alt-only");
		assertTrue(ModifierKey.CTRL.matches(0x0040), "Ctrl matches Left Ctrl (SDL 0x0040)");
		assertTrue(ModifierKey.CTRL.matches(0x0080), "Ctrl matches Right Ctrl (SDL 0x0080)");
		assertTrue(ModifierKey.SHIFT.matches(0x0001), "Shift matches Left Shift (SDL 0x0001)");
		assertTrue(ModifierKey.SHIFT.matches(0x0002), "Shift matches Right Shift (SDL 0x0002)");
		assertTrue(ModifierKey.NONE.matches(0x0000), "None matches unmodified key");
		assertTrue(ModifierKey.NONE.matches(0x2000), "None matches unmodified key with CapsLock");
		assertFalse(ModifierKey.NONE.matches(0x0100), "None rejects Alt-modified key");

		// Boolean overload used by KeyEvent.hasShiftDown() / hasControlDown() / hasAltDown()
		assertTrue(ModifierKey.ALT.matches(false, false, true), "Boolean Alt matches");
		assertFalse(ModifierKey.ALT.matches(true, false, true), "Boolean Shift+Alt rejected by ALT");
		assertTrue(ModifierKey.CTRL.matches(false, true, false), "Boolean Ctrl matches");
		assertTrue(ModifierKey.SHIFT.matches(true, false, false), "Boolean Shift matches");
		assertTrue(ModifierKey.NONE.matches(false, false, false), "Boolean None matches");
	}

	private static void testCommandRegistrationAndPermissions() {
		CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
		LightOverlayCommand.registerCommands(dispatcher, null, Commands.CommandSelection.INTEGRATED);

		CommandNode<CommandSourceStack> root = dispatcher.getRoot().getChild("lightoverlay");
		assertTrue(root != null && root.getCommand() != null, "/lightoverlay executable root node registered");
		CommandNode<CommandSourceStack> statusNode = root.getChild("status");
		assertTrue(statusNode != null && statusNode.getCommand() != null, "/lightoverlay status registered");
		CommandNode<CommandSourceStack> reloadNode = root.getChild("reload");
		assertTrue(reloadNode != null && reloadNode.getCommand() != null, "/lightoverlay reload registered");

		assertFalse(LightOverlayCommand.hasOperatorPermission((CommandSourceStack) null), "Null source denied");
		assertFalse(LightOverlayCommand.hasOperatorPermission((PermissionSet) null), "Null permissions denied");
		assertFalse(LightOverlayCommand.hasOperatorPermission(PermissionSet.NO_PERMISSIONS), "Non-OP denied");
		assertTrue(LightOverlayCommand.hasOperatorPermission(PermissionSet.ALL_PERMISSIONS), "OP allowed");
		assertTrue(root.getRequirement() instanceof PermissionProviderCheck<?>, "Brigadier requirement is vanilla PermissionProviderCheck");
		PermissionProviderCheck<?> providerCheck = (PermissionProviderCheck<?>) root.getRequirement();
		assertFalse(providerCheck.test(() -> PermissionSet.NO_PERMISSIONS), "PermissionProviderCheck denies non-OP");
		assertTrue(providerCheck.test(() -> PermissionSet.ALL_PERMISSIONS), "PermissionProviderCheck allows OP");
	}

	private static void testLanguageKeyParity() throws Exception {
		Path enPath = Path.of("src/main/resources/assets/lightoverlay/lang/en_us.json");
		Path jaPath = Path.of("src/main/resources/assets/lightoverlay/lang/ja_jp.json");
		assertTrue(Files.exists(enPath), "en_us.json exists");
		assertTrue(Files.exists(jaPath), "ja_jp.json exists");

		JsonObject enObj = JsonParser.parseString(Files.readString(enPath, StandardCharsets.UTF_8)).getAsJsonObject();
		JsonObject jaObj = JsonParser.parseString(Files.readString(jaPath, StandardCharsets.UTF_8)).getAsJsonObject();
		assertEquals(enObj.keySet(), jaObj.keySet(), "en_us.json and ja_jp.json keys must match exactly");
	}

	private static void testOverlayAtlasExists() {
		Path atlas = Path.of("src/client/resources/assets/lightoverlay/textures/overlay_atlas.png");
		Path icon = Path.of("src/main/resources/assets/lightoverlay/icon.png");
		assertTrue(Files.exists(atlas), "overlay_atlas.png exists");
		assertTrue(Files.exists(icon), "icon.png exists");
	}

	private static void testMinecraftVersionRangePredicate() throws Exception {
		VersionPredicate predicate = VersionPredicate.parse(">=26.3 <27.0");
		assertFalse(predicate.test(Version.parse("26.1")), "MC 26.1 excluded");
		assertFalse(predicate.test(Version.parse("26.2")), "MC 26.2 excluded");
		assertTrue(predicate.test(Version.parse("26.3")), "MC 26.3 matched");
		assertTrue(predicate.test(Version.parse("26.4")), "MC 26.4 matched");
		assertTrue(predicate.test(Version.parse("26.4.1")), "MC 26.4.1 matched");
		assertFalse(predicate.test(Version.parse("27.0")), "MC 27.0 excluded");
	}

	private static void assertTrue(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError("Assertion failed: " + message);
		}
		passed++;
	}

	private static void assertFalse(boolean condition, String message) {
		if (condition) {
			throw new AssertionError("Assertion failed (expected false): " + message);
		}
		passed++;
	}

	private static void assertEquals(Object expected, Object actual, String message) {
		if (expected == null ? actual != null : !expected.equals(actual)) {
			throw new AssertionError("Assertion failed: " + message + " (expected=" + expected + ", actual=" + actual + ")");
		}
		passed++;
	}
}
