package com.lightoverlay.core;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * Minecraft 26.3+ vanilla-compliant hostile mob spawn ground & light classification rules,
 * plus compact 64-bit entry packing for zero-GC chunk overlay caches.
 */
public final class LightSpawnRules {
	public static final int EDGE_NORTH = 1 << 0; // -Z
	public static final int EDGE_SOUTH = 1 << 1; // +Z
	public static final int EDGE_WEST  = 1 << 2; // -X
	public static final int EDGE_EAST  = 1 << 3; // +X
	public static final int EDGE_ALL   = EDGE_NORTH | EDGE_SOUTH | EDGE_WEST | EDGE_EAST;

	private static final int Y_BIAS = 4096;

	public enum SpawnSafety {
		SAFE(0),
		NIGHT_SPAWNABLE(1),
		ALWAYS_SPAWNABLE(2);

		private final int code;

		SpawnSafety(int code) {
			this.code = code;
		}

		public int code() {
			return code;
		}

		public static SpawnSafety fromCode(int code) {
			return switch (code) {
				case 1 -> NIGHT_SPAWNABLE;
				case 2 -> ALWAYS_SPAWNABLE;
				default -> SAFE;
			};
		}
	}

	private LightSpawnRules() {
	}

	/**
	 * Classifies hostile mob spawn safety according to Minecraft 26.3+ dimension rules:
	 * - Overworld (blockLightLimit=0, hasSkyLight=true):
	 *   blockLight >= 1 -> SAFE (green O)
	 *   blockLight == 0 && skyLight > 0 -> NIGHT_SPAWNABLE (yellow X)
	 *   blockLight == 0 && skyLight == 0 -> ALWAYS_SPAWNABLE (red X)
	 * - Nether (blockLightLimit=11, hasSkyLight=false):
	 *   blockLight > 11 -> SAFE
	 *   blockLight <= 11 -> ALWAYS_SPAWNABLE
	 * - End (blockLightLimit=0, hasSkyLight=false):
	 *   blockLight >= 1 -> SAFE
	 *   blockLight == 0 -> ALWAYS_SPAWNABLE
	 */
	public static SpawnSafety classifyLight(
		int blockLight,
		int skyLight,
		int monsterSpawnBlockLightLimit,
		boolean hasSkyLight
	) {
		int clampedBlock = Math.max(0, Math.min(15, blockLight));
		int clampedSky = Math.max(0, Math.min(15, skyLight));

		if (monsterSpawnBlockLightLimit < 15 && clampedBlock > monsterSpawnBlockLightLimit) {
			return SpawnSafety.SAFE;
		}
		if (!hasSkyLight) {
			return SpawnSafety.ALWAYS_SPAWNABLE;
		}
		return clampedSky > 0 ? SpawnSafety.NIGHT_SPAWNABLE : SpawnSafety.ALWAYS_SPAWNABLE;
	}

	public static SpawnSafety classifyAtFeet(Level level, BlockPos feetPos) {
		DimensionType dimType = level.dimensionType();
		int blockLight = level.getBrightness(LightLayer.BLOCK, feetPos);
		int skyLight = dimType.hasSkyLight() ? level.getBrightness(LightLayer.SKY, feetPos) : 0;
		return classifyLight(blockLight, skyLight, dimType.monsterSpawnBlockLightLimit(), dimType.hasSkyLight());
	}

	/**
	 * Checks whether a hostile ground mob (represented by Zombie) can spawn on top of {@code groundPos}
	 * according to MC 26.3+ vanilla block surface and 2-block-tall clearance rules.
	 */
	public static boolean isSpawnableGround(LevelReader level, BlockPos groundPos) {
		BlockState groundState = level.getBlockState(groundPos);
		if (groundState.isAir() || !groundState.getFluidState().isEmpty()) {
			return false;
		}
		if (!groundState.isValidSpawn(level, groundPos, EntityTypes.ZOMBIE)) {
			return false;
		}

		BlockPos feetPos = groundPos.above();
		BlockState feetState = level.getBlockState(feetPos);
		// Require the block directly above the ground surface to be an air block (includes cave_air/void_air),
		// preventing overlays from appearing under stairs, slabs, torches, carpets, fences, or roofs.
		if (!feetState.isAir()) {
			return false;
		}

		BlockPos headPos = feetPos.above();
		BlockState headState = level.getBlockState(headPos);
		if (!headState.getCollisionShape(level, headPos).isEmpty()) {
			return false;
		}
		return NaturalSpawner.isValidEmptySpawnBlock(level, headPos, headState, headState.getFluidState(), EntityTypes.ZOMBIE);
	}

	/**
	 * Computes which of the 4 horizontal sides (N/S/W/E) of {@code groundPos} are exposed
	 * (not occluded by an adjacent full sturdy face) so elevated block rims render cleanly
	 * when looking up from below.
	 */
	public static int computeExposedEdgesMask(LevelReader level, BlockPos groundPos) {
		int mask = 0;
		if (isSideExposed(level, groundPos.north(), Direction.SOUTH)) {
			mask |= EDGE_NORTH;
		}
		if (isSideExposed(level, groundPos.south(), Direction.NORTH)) {
			mask |= EDGE_SOUTH;
		}
		if (isSideExposed(level, groundPos.west(), Direction.EAST)) {
			mask |= EDGE_WEST;
		}
		if (isSideExposed(level, groundPos.east(), Direction.WEST)) {
			mask |= EDGE_EAST;
		}
		return mask;
	}

	private static boolean isSideExposed(LevelReader level, BlockPos neighborPos, Direction faceTowardBlock) {
		BlockState neighbor = level.getBlockState(neighborPos);
		if (neighbor.isAir() || !neighbor.canOcclude()) {
			return true;
		}
		return !neighbor.isFaceSturdy(level, neighborPos, faceTowardBlock);
	}

	/**
	 * Bit-packs a chunk-local overlay entry into a single 64-bit long (zero object allocation):
	 * - bits  0..3 : localX (0..15)
	 * - bits  4..7 : localZ (0..15)
	 * - bits  8..23: biasedY (y + 4096)
	 * - bits 24..27: blockLight (0..15)
	 * - bits 28..29: safety code (0..2)
	 * - bits 30..33: exposedEdges mask (0..15)
	 */
	public static long packEntry(int localX, int y, int localZ, int blockLight, SpawnSafety safety, int exposedEdges) {
		long lx = localX & 0xFL;
		long lz = localZ & 0xFL;
		long by = (y + Y_BIAS) & 0xFFFFL;
		long bl = Math.max(0, Math.min(15, blockLight)) & 0xFL;
		long sc = (safety == null ? 0L : safety.code()) & 0x3L;
		long ed = exposedEdges & 0xFL;
		return lx | (lz << 4) | (by << 8) | (bl << 24) | (sc << 28) | (ed << 30);
	}

	public static int unpackLocalX(long packed) {
		return (int) (packed & 0xFL);
	}

	public static int unpackLocalZ(long packed) {
		return (int) ((packed >>> 4) & 0xFL);
	}

	public static int unpackY(long packed) {
		return (int) ((packed >>> 8) & 0xFFFFL) - Y_BIAS;
	}

	public static int unpackBlockLight(long packed) {
		return (int) ((packed >>> 24) & 0xFL);
	}

	public static SpawnSafety unpackSafety(long packed) {
		return SpawnSafety.fromCode((int) ((packed >>> 28) & 0x3L));
	}

	public static int unpackExposedEdges(long packed) {
		return (int) ((packed >>> 30) & 0xFL);
	}
}
