package com.lightoverlay.client.cache;

import com.lightoverlay.config.LightOverlayConfig;
import com.lightoverlay.config.LightOverlayConfigManager;
import com.lightoverlay.core.LightSpawnRules;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * High-performance chunk-indexed overlay cache supporting horizontal radius up to 64 blocks
 * and vertical radius up to 32 blocks with bounded per-tick CPU budget (<= 2.5ms).
 */
public final class LightOverlayChunkCache {
	private static final long TICK_TIME_BUDGET_NS = 2_500_000L; // 2.5ms max per client tick
	private static final int NEAR_REFRESH_CHUNK_RADIUS = 2;
	private static final int NEAR_REFRESH_INTERVAL_TICKS = 20;

	public static final class CachedChunk {
		public final int chunkX;
		public final int chunkZ;
		public long[] entries = new long[0];
		public int count = 0;
		public int scanMinY = Integer.MIN_VALUE;
		public int scanMaxY = Integer.MIN_VALUE;
		public AABB bounds = null;
		public boolean dirty = true;
		public long lastScanTick = -1000L;

		CachedChunk(int chunkX, int chunkZ) {
			this.chunkX = chunkX;
			this.chunkZ = chunkZ;
		}
	}

	private static final Map<Long, CachedChunk> CHUNKS = new HashMap<>();
	private static long clientTickCounter = 0L;
	private static int lastCenterY = Integer.MIN_VALUE;
	private static int rollingCursor = 0;

	// Scratch buffer reused on client tick thread to avoid GC churn during chunk scans
	private static long[] scratchBuffer = new long[512];

	private LightOverlayChunkCache() {
	}

	public static Collection<CachedChunk> getCachedChunks() {
		return CHUNKS.values();
	}

	public static int getCachedChunkCount() {
		return CHUNKS.size();
	}

	public static void clearAll() {
		CHUNKS.clear();
		lastCenterY = Integer.MIN_VALUE;
	}

	public static void markAllDirty() {
		for (CachedChunk cached : CHUNKS.values()) {
			cached.dirty = true;
		}
	}

	public static void onChunkLoad(ChunkPos pos) {
		if (pos == null) {
			return;
		}
		markChunkAndNeighborsDirty(pos.x(), pos.z());
	}

	public static void onChunkUnload(ChunkPos pos) {
		if (pos == null) {
			return;
		}
		CHUNKS.remove(pos.pack());
	}

	/**
	 * Invoked whenever a chunk section changes on the client (block placement/break or light update).
	 * Marks the section's chunk and immediate neighbors dirty for rapid incremental re-scan.
	 */
	public static void onSectionDirty(int sectionX, int sectionY, int sectionZ) {
		if (!LightOverlayConfigManager.get().enabled) {
			return;
		}
		markChunkAndNeighborsDirty(sectionX, sectionZ);
	}

	private static void markChunkAndNeighborsDirty(int cx, int cz) {
		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 1; dz++) {
				CachedChunk cached = CHUNKS.get(ChunkPos.pack(cx + dx, cz + dz));
				if (cached != null) {
					cached.dirty = true;
				}
			}
		}
	}

	public static void onClientTick(Minecraft mc) {
		clientTickCounter++;
		LightOverlayConfig cfg = LightOverlayConfigManager.get();
		if (!cfg.enabled || mc == null || mc.level == null || mc.player == null) {
			if (!CHUNKS.isEmpty()) {
				clearAll();
			}
			return;
		}

		ClientLevel level = mc.level;
		BlockPos playerPos = mc.player.blockPosition();
		int centerChunkX = playerPos.getX() >> 4;
		int centerChunkZ = playerPos.getZ() >> 4;
		int centerY = playerPos.getY();

		int chunkRadius = (cfg.horizontalRadius + 15) >> 4;
		int minY = Math.max(level.getMinY(), centerY - cfg.verticalRadius);
		int maxY = Math.min(level.getMaxY() - 2, centerY + cfg.verticalRadius);

		// If player moved vertically by >= 6 blocks, mark cached chunks whose scan window no longer covers [minY, maxY]
		if (lastCenterY == Integer.MIN_VALUE || Math.abs(centerY - lastCenterY) >= 6) {
			lastCenterY = centerY;
			for (CachedChunk cached : CHUNKS.values()) {
				if (cached.scanMinY > minY || cached.scanMaxY < maxY) {
					cached.dirty = true;
				}
			}
		}

		// Evict chunks outside active radius (+1 buffer)
		int evictRadius = chunkRadius + 1;
		Iterator<Map.Entry<Long, CachedChunk>> it = CHUNKS.entrySet().iterator();
		while (it.hasNext()) {
			CachedChunk c = it.next().getValue();
			if (Math.abs(c.chunkX - centerChunkX) > evictRadius || Math.abs(c.chunkZ - centerChunkZ) > evictRadius) {
				it.remove();
			}
		}

		// Collect dirty or missing chunks within radius, prioritized by distance to player
		List<CachedChunk> candidates = new ArrayList<>();
		for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
			for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
				int cx = centerChunkX + dx;
				int cz = centerChunkZ + dz;
				if (!level.getChunkSource().hasChunk(cx, cz)) {
					continue;
				}
				long key = ChunkPos.pack(cx, cz);
				CachedChunk cached = CHUNKS.get(key);
				if (cached == null) {
					cached = new CachedChunk(cx, cz);
					CHUNKS.put(key, cached);
				}
				boolean nearStale = Math.abs(dx) <= NEAR_REFRESH_CHUNK_RADIUS
					&& Math.abs(dz) <= NEAR_REFRESH_CHUNK_RADIUS
					&& (clientTickCounter - cached.lastScanTick) >= NEAR_REFRESH_INTERVAL_TICKS;
				if (cached.dirty || nearStale) {
					candidates.add(cached);
				}
			}
		}

		// Periodic rolling refresh of 1 nearby chunk so light propagation updates are always caught promptly
		if (candidates.isEmpty() && !CHUNKS.isEmpty()) {
			int span = (NEAR_REFRESH_CHUNK_RADIUS * 2) + 1;
			int idx = Math.floorMod(rollingCursor++, span * span);
			int rdx = (idx % span) - NEAR_REFRESH_CHUNK_RADIUS;
			int rdz = (idx / span) - NEAR_REFRESH_CHUNK_RADIUS;
			CachedChunk rolling = CHUNKS.get(ChunkPos.pack(centerChunkX + rdx, centerChunkZ + rdz));
			if (rolling != null) {
				candidates.add(rolling);
			}
		}

		if (candidates.isEmpty()) {
			return;
		}

		candidates.sort(Comparator.comparingInt(c -> {
			int ddx = c.chunkX - centerChunkX;
			int ddz = c.chunkZ - centerChunkZ;
			return ddx * ddx + ddz * ddz;
		}));

		long deadlineNs = System.nanoTime() + TICK_TIME_BUDGET_NS;
		int budget = cfg.maxChunksPerTick;
		int scanned = 0;

		for (CachedChunk target : candidates) {
			if (scanned >= budget) {
				break;
			}
			if (scanned > 0 && System.nanoTime() >= deadlineNs) {
				break;
			}
			LevelChunk chunk = level.getChunkSource().getChunk(target.chunkX, target.chunkZ, false);
			if (chunk == null) {
				continue;
			}
			scanChunk(level, chunk, target, minY, maxY);
			scanned++;
		}
	}

	private static void scanChunk(
		ClientLevel level,
		LevelChunk chunk,
		CachedChunk target,
		int minY,
		int maxY
	) {
		int baseX = target.chunkX << 4;
		int baseZ = target.chunkZ << 4;
		DimensionType dimType = level.dimensionType();
		int blockLightLimit = dimType.monsterSpawnBlockLightLimit();
		boolean hasSkyLight = dimType.hasSkyLight();

		BlockPos.MutableBlockPos groundPos = new BlockPos.MutableBlockPos();
		BlockPos.MutableBlockPos feetPos = new BlockPos.MutableBlockPos();

		int count = 0;
		int foundMinY = Integer.MAX_VALUE;
		int foundMaxY = Integer.MIN_VALUE;

		for (int lx = 0; lx < 16; lx++) {
			int wx = baseX + lx;
			for (int lz = 0; lz < 16; lz++) {
				int wz = baseZ + lz;
				for (int y = minY; y <= maxY; y++) {
					groundPos.set(wx, y, wz);
					if (!LightSpawnRules.isSpawnableGround(level, groundPos)) {
						continue;
					}
					feetPos.set(wx, y + 1, wz);
					int blockLight = level.getBrightness(LightLayer.BLOCK, feetPos);
					int skyLight = hasSkyLight ? level.getBrightness(LightLayer.SKY, feetPos) : 0;
					LightSpawnRules.SpawnSafety safety = LightSpawnRules.classifyLight(
						blockLight,
						skyLight,
						blockLightLimit,
						hasSkyLight
					);
					int exposedEdges = LightSpawnRules.computeExposedEdgesMask(level, groundPos);
					long packed = LightSpawnRules.packEntry(lx, y, lz, blockLight, safety, exposedEdges);

					if (count >= scratchBuffer.length) {
						scratchBuffer = Arrays.copyOf(scratchBuffer, scratchBuffer.length * 2);
					}
					scratchBuffer[count++] = packed;
					if (y < foundMinY) {
						foundMinY = y;
					}
					if (y > foundMaxY) {
						foundMaxY = y;
					}
				}
			}
		}

		if (count == 0) {
			target.entries = new long[0];
			target.count = 0;
			target.bounds = null;
		} else {
			target.entries = Arrays.copyOf(scratchBuffer, count);
			target.count = count;
			target.bounds = new AABB(baseX, foundMinY, baseZ, baseX + 16.0, foundMaxY + 2.0, baseZ + 16.0);
		}
		target.scanMinY = minY;
		target.scanMaxY = maxY;
		target.dirty = false;
		target.lastScanTick = clientTickCounter;
	}
}
