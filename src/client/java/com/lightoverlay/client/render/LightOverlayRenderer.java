package com.lightoverlay.client.render;

import com.lightoverlay.LightOverlayMod;
import com.lightoverlay.client.cache.LightOverlayChunkCache;
import com.lightoverlay.config.DisplayMode;
import com.lightoverlay.config.LightOverlayConfig;
import com.lightoverlay.config.LightOverlayConfigManager;
import com.lightoverlay.core.LightSpawnRules;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * Renders ground light-level numbers or O/X safety symbols flat on top of default block textures,
 * plus elevated-block colored edge rims so higher blocks can be identified when looking up from below.
 *
 * Uses dynamic Proxy registration on {@code LevelRenderEvents.COLLECT_SUBMITS} so the same JAR
 * runs cleanly on both Minecraft 26.3 ({@code LevelRenderContext}) and 26.4.1+ ({@code LevelSubmitContext}),
 * and submits through vanilla {@link SubmitNodeCollector} for full Sodium/Iris shader compatibility.
 */
public final class LightOverlayRenderer {
	public static final Identifier ATLAS_TEXTURE = Identifier.fromNamespaceAndPath(
		LightOverlayMod.MOD_ID,
		"textures/overlay_atlas.png"
	);

	private static final int FULL_BRIGHT = 0x00F000F0; // (15 << 20) | (15 << 4), cross-version safe
	private static final int ATLAS_COLS = 8;
	private static final int ATLAS_ROWS = 4;
	private static final int CELL_CIRCLE = 16;
	private static final int CELL_CROSS = 17;
	private static final int CELL_SOLID = 18;

	// UV range sampled from the interior of cell 18 (solid white tile) to avoid texture bleeding
	private static final float SOLID_U0 = ((CELL_SOLID % ATLAS_COLS) + 0.25F) / ATLAS_COLS;
	private static final float SOLID_U1 = ((CELL_SOLID % ATLAS_COLS) + 0.75F) / ATLAS_COLS;
	private static final float SOLID_V0 = ((CELL_SOLID / ATLAS_COLS) + 0.25F) / ATLAS_ROWS;
	private static final float SOLID_V1 = ((CELL_SOLID / ATLAS_COLS) + 0.75F) / ATLAS_ROWS;

	// Cached reflection handles resolved once on first frame
	private static volatile Method submitCollectorMethod;
	private static volatile Method poseStackMethod;
	private static volatile Method levelStateMethod;

	private LightOverlayRenderer() {
	}

	@SuppressWarnings("unchecked")
	public static void register() {
		try {
			Class<?> listenerInterface = LevelRenderEvents.CollectSubmits.class;
			Object proxy = Proxy.newProxyInstance(
				listenerInterface.getClassLoader(),
				new Class<?>[] { listenerInterface },
				(p, method, args) -> {
					if (args != null && args.length == 1 && args[0] != null) {
						onCollectSubmits(args[0]);
					}
					return null;
				}
			);
			@SuppressWarnings("rawtypes")
			net.fabricmc.fabric.api.event.Event rawEvent = LevelRenderEvents.COLLECT_SUBMITS;
			rawEvent.register(proxy);
		} catch (Throwable t) {
			LightOverlayMod.LOGGER.error("Failed to register Light Level Overlay world renderer.", t);
		}
	}

	private static void onCollectSubmits(Object context) {
		LightOverlayConfig cfg = LightOverlayConfigManager.get();
		if (!cfg.enabled) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		if (mc == null || mc.level == null || mc.player == null) {
			return;
		}
		if (LightOverlayChunkCache.getCachedChunkCount() == 0) {
			return;
		}

		try {
			if (submitCollectorMethod == null) {
				Class<?> ctxClass = context.getClass();
				submitCollectorMethod = ctxClass.getMethod("submitNodeCollector");
				poseStackMethod = ctxClass.getMethod("poseStack");
				levelStateMethod = ctxClass.getMethod("levelState");
			}
			SubmitNodeCollector collector = (SubmitNodeCollector) submitCollectorMethod.invoke(context);
			PoseStack poseStack = (PoseStack) poseStackMethod.invoke(context);
			LevelRenderState levelState = (LevelRenderState) levelStateMethod.invoke(context);
			if (collector == null || poseStack == null || levelState == null || levelState.cameraRenderState == null) {
				return;
			}

			final CameraRenderState camState = levelState.cameraRenderState;
			final LightOverlayConfig activeCfg = cfg;
			collector.submitCustomGeometry(
				poseStack,
				RenderTypes.entityTranslucent(ATLAS_TEXTURE),
				(pose, consumer) -> renderOverlayBatch(pose, consumer, camState, activeCfg)
			);
		} catch (Throwable t) {
			LightOverlayMod.LOGGER.error("Error submitting Light Level Overlay geometry.", t);
		}
	}

	private static void renderOverlayBatch(
		PoseStack.Pose pose,
		VertexConsumer consumer,
		CameraRenderState camState,
		LightOverlayConfig cfg
	) {
		Vec3 camPos = camState.pos;
		if (camPos == null) {
			return;
		}
		Frustum frustum = camState.cullFrustum;

		double camX = camPos.x;
		double camY = camPos.y;
		double camZ = camPos.z;
		double maxDistSq = (double) cfg.horizontalRadius * (double) cfg.horizontalRadius;
		int maxVert = cfg.verticalRadius;
		int alpha = Math.max(64, Math.min(255, Math.round(cfg.overlayOpacity * 255.0F)));
		int rimAlpha = Math.max(96, Math.min(255, Math.round(Math.min(1.0F, cfg.overlayOpacity + 0.08F) * 255.0F)));

		// Snap top-face glyph orientation to 90-degree increments facing the viewer so digits stay upright
		int rotationSteps = computeQuarterTurnRotation(camState.yRot);
		boolean symbolsMode = cfg.displayMode == DisplayMode.SYMBOLS;
		boolean showEdges = cfg.showElevatedEdges;

		for (LightOverlayChunkCache.CachedChunk cached : LightOverlayChunkCache.getCachedChunks()) {
			int count = cached.count;
			if (count <= 0) {
				continue;
			}
			if (frustum != null && cached.bounds != null && !frustum.isVisible(cached.bounds)) {
				continue;
			}

			int baseX = cached.chunkX << 4;
			int baseZ = cached.chunkZ << 4;
			long[] entries = cached.entries;

			for (int i = 0; i < count; i++) {
				long packed = entries[i];
				int bx = baseX + LightSpawnRules.unpackLocalX(packed);
				int by = LightSpawnRules.unpackY(packed);
				int bz = baseZ + LightSpawnRules.unpackLocalZ(packed);

				double dx = (bx + 0.5) - camX;
				double dz = (bz + 0.5) - camZ;
				if (dx * dx + dz * dz > maxDistSq) {
					continue;
				}
				double dy = (by + 1.0) - camY;
				if (Math.abs(dy) > maxVert) {
					continue;
				}

				int blockLight = LightSpawnRules.unpackBlockLight(packed);
				LightSpawnRules.SpawnSafety safety = LightSpawnRules.unpackSafety(packed);
				int exposedEdges = LightSpawnRules.unpackExposedEdges(packed);

				float rx = (float) (bx - camX);
				float ry = (float) (by - camY);
				float rz = (float) (bz - camZ);

				int rgb = pickOverlayRgb(symbolsMode, safety, blockLight);
				int r = (rgb >> 16) & 0xFF;
				int g = (rgb >> 8) & 0xFF;
				int b = rgb & 0xFF;

				// 1. Flat top-surface glyph (drawn slightly above top texture face to prevent z-fighting)
				int cell = symbolsMode
					? (safety == LightSpawnRules.SpawnSafety.SAFE ? CELL_CIRCLE : CELL_CROSS)
					: blockLight;
				emitTopGlyphQuad(pose, consumer, rx, ry + 1.006F, rz, cell, rotationSteps, r, g, b, alpha);

				// 2. Elevated block colored edge rim (visible even when looking up from below)
				if (showEdges && exposedEdges != 0) {
					int edgeRgb = pickSafetyRgb(safety);
					int er = (edgeRgb >> 16) & 0xFF;
					int eg = (edgeRgb >> 8) & 0xFF;
					int eb = edgeRgb & 0xFF;
					boolean elevated = (by + 1.0D) > (camY - 0.6D);

					if (elevated) {
						emitElevatedSideRims(pose, consumer, rx, ry, rz, exposedEdges, er, eg, eb, rimAlpha);
					} else {
						emitTopEdgeAccent(pose, consumer, rx, ry + 1.005F, rz, exposedEdges, er, eg, eb, (int) (alpha * 0.65F));
					}
				}
			}
		}
	}

	private static int computeQuarterTurnRotation(float yRot) {
		float normalized = ((yRot % 360.0F) + 360.0F) % 360.0F;
		return Math.round(normalized / 90.0F) & 3;
	}

	public static int pickSafetyRgb(LightSpawnRules.SpawnSafety safety) {
		return switch (safety) {
			case SAFE -> 0x2EE86C;            // Emerald green
			case NIGHT_SPAWNABLE -> 0xFFD60A; // Bright yellow
			case ALWAYS_SPAWNABLE -> 0xFF3B30;// Vivid red
		};
	}

	public static int pickOverlayRgb(boolean symbolsMode, LightSpawnRules.SpawnSafety safety, int blockLight) {
		if (symbolsMode) {
			return pickSafetyRgb(safety);
		}
		// Number mode color coding: 0 (spawnable) red/yellow, >=1 safe cyan -> mint -> crisp white
		if (safety == LightSpawnRules.SpawnSafety.ALWAYS_SPAWNABLE) {
			return 0xFF3B30;
		}
		if (safety == LightSpawnRules.SpawnSafety.NIGHT_SPAWNABLE) {
			return 0xFFD60A;
		}
		if (blockLight <= 3) {
			return 0x64D2FF; // Light cyan
		}
		if (blockLight <= 7) {
			return 0x6BFF95; // Soft mint green
		}
		return 0xFFFFFF; // Crisp white for bright blocks (8..15)
	}

	private static void emitTopGlyphQuad(
		PoseStack.Pose pose,
		VertexConsumer vc,
		float x,
		float y,
		float z,
		int cellIndex,
		int rotationSteps,
		int r,
		int g,
		int b,
		int a
	) {
		int col = cellIndex % ATLAS_COLS;
		int row = cellIndex / ATLAS_COLS;
		float eps = 0.001F;
		float u0 = (float) col / ATLAS_COLS + eps;
		float u1 = (float) (col + 1) / ATLAS_COLS - eps;
		float v0 = (float) row / ATLAS_ROWS + eps;
		float v1 = (float) (row + 1) / ATLAS_ROWS - eps;

		// Corner UV coordinates before rotation: (NW, SW, SE, NE)
		float[] us = { u0, u0, u1, u1 };
		float[] vs = { v0, v1, v1, v0 };

		int i0 = rotationSteps & 3;
		int i1 = (rotationSteps + 1) & 3;
		int i2 = (rotationSteps + 2) & 3;
		int i3 = (rotationSteps + 3) & 3;

		float pad = 0.08F;
		float x0 = x + pad;
		float x1 = x + 1.0F - pad;
		float z0 = z + pad;
		float z1 = z + 1.0F - pad;

		// Counter-clockwise when viewed from above (+Y normal)
		emitVertex(vc, pose, x0, y, z0, r, g, b, a, us[i0], vs[i0], 0.0F, 1.0F, 0.0F);
		emitVertex(vc, pose, x0, y, z1, r, g, b, a, us[i1], vs[i1], 0.0F, 1.0F, 0.0F);
		emitVertex(vc, pose, x1, y, z1, r, g, b, a, us[i2], vs[i2], 0.0F, 1.0F, 0.0F);
		emitVertex(vc, pose, x1, y, z0, r, g, b, a, us[i3], vs[i3], 0.0F, 1.0F, 0.0F);
	}

	/**
	 * Draws colored rim bands along the upper edge of exposed vertical block faces plus a subtle
	 * downward-facing overhang lip so players looking up from below immediately see whether
	 * an elevated block is safe (green), night-spawnable (yellow), or always-spawnable (red).
	 */
	private static void emitElevatedSideRims(
		PoseStack.Pose pose,
		VertexConsumer vc,
		float x,
		float y,
		float z,
		int exposedEdges,
		int r,
		int g,
		int b,
		int a
	) {
		float yBot = y + 0.928F;
		float yTop = y + 1.006F;
		float lipY = y + 0.996F;
		float out = 0.005F;
		float lipOut = 0.020F;

		// North face (-Z)
		if ((exposedEdges & LightSpawnRules.EDGE_NORTH) != 0) {
			float nz = z - out;
			emitQuadSolid(vc, pose,
				x + 1.0F, yTop, nz,
				x + 1.0F, yBot, nz,
				x,        yBot, nz,
				x,        yTop, nz,
				r, g, b, a, 0.0F, 0.0F, -1.0F);
			// Downward lip visible from straight below
			emitQuadSolid(vc, pose,
				x,        lipY, z - lipOut,
				x + 1.0F, lipY, z - lipOut,
				x + 1.0F, lipY, z,
				x,        lipY, z,
				r, g, b, a, 0.0F, -1.0F, 0.0F);
		}

		// South face (+Z)
		if ((exposedEdges & LightSpawnRules.EDGE_SOUTH) != 0) {
			float sz = z + 1.0F + out;
			emitQuadSolid(vc, pose,
				x,        yTop, sz,
				x,        yBot, sz,
				x + 1.0F, yBot, sz,
				x + 1.0F, yTop, sz,
				r, g, b, a, 0.0F, 0.0F, 1.0F);
			emitQuadSolid(vc, pose,
				x,        lipY, z + 1.0F,
				x + 1.0F, lipY, z + 1.0F,
				x + 1.0F, lipY, z + 1.0F + lipOut,
				x,        lipY, z + 1.0F + lipOut,
				r, g, b, a, 0.0F, -1.0F, 0.0F);
		}

		// West face (-X)
		if ((exposedEdges & LightSpawnRules.EDGE_WEST) != 0) {
			float wx = x - out;
			emitQuadSolid(vc, pose,
				wx, yTop, z,
				wx, yBot, z,
				wx, yBot, z + 1.0F,
				wx, yTop, z + 1.0F,
				r, g, b, a, -1.0F, 0.0F, 0.0F);
			emitQuadSolid(vc, pose,
				x - lipOut, lipY, z,
				x,          lipY, z,
				x,          lipY, z + 1.0F,
				x - lipOut, lipY, z + 1.0F,
				r, g, b, a, 0.0F, -1.0F, 0.0F);
		}

		// East face (+X)
		if ((exposedEdges & LightSpawnRules.EDGE_EAST) != 0) {
			float ex = x + 1.0F + out;
			emitQuadSolid(vc, pose,
				ex, yTop, z + 1.0F,
				ex, yBot, z + 1.0F,
				ex, yBot, z,
				ex, yTop, z,
				r, g, b, a, 1.0F, 0.0F, 0.0F);
			emitQuadSolid(vc, pose,
				x + 1.0F,          lipY, z,
				x + 1.0F + lipOut, lipY, z,
				x + 1.0F + lipOut, lipY, z + 1.0F,
				x + 1.0F,          lipY, z + 1.0F,
				r, g, b, a, 0.0F, -1.0F, 0.0F);
		}
	}

	private static void emitTopEdgeAccent(
		PoseStack.Pose pose,
		VertexConsumer vc,
		float x,
		float y,
		float z,
		int exposedEdges,
		int r,
		int g,
		int b,
		int a
	) {
		float w = 0.0225F;
		if ((exposedEdges & LightSpawnRules.EDGE_NORTH) != 0) {
			emitQuadSolid(vc, pose, x, y, z, x, y, z + w, x + 1.0F, y, z + w, x + 1.0F, y, z, r, g, b, a, 0.0F, 1.0F, 0.0F);
		}
		if ((exposedEdges & LightSpawnRules.EDGE_SOUTH) != 0) {
			emitQuadSolid(vc, pose, x, y, z + 1.0F - w, x, y, z + 1.0F, x + 1.0F, y, z + 1.0F, x + 1.0F, y, z + 1.0F - w, r, g, b, a, 0.0F, 1.0F, 0.0F);
		}
		if ((exposedEdges & LightSpawnRules.EDGE_WEST) != 0) {
			emitQuadSolid(vc, pose, x, y, z, x, y, z + 1.0F, x + w, y, z + 1.0F, x + w, y, z, r, g, b, a, 0.0F, 1.0F, 0.0F);
		}
		if ((exposedEdges & LightSpawnRules.EDGE_EAST) != 0) {
			emitQuadSolid(vc, pose, x + 1.0F - w, y, z, x + 1.0F - w, y, z + 1.0F, x + 1.0F, y, z + 1.0F, x + 1.0F, y, z, r, g, b, a, 0.0F, 1.0F, 0.0F);
		}
	}

	private static void emitQuadSolid(
		VertexConsumer vc,
		PoseStack.Pose pose,
		float x0, float y0, float z0,
		float x1, float y1, float z1,
		float x2, float y2, float z2,
		float x3, float y3, float z3,
		int r, int g, int b, int a,
		float nx, float ny, float nz
	) {
		emitVertex(vc, pose, x0, y0, z0, r, g, b, a, SOLID_U0, SOLID_V0, nx, ny, nz);
		emitVertex(vc, pose, x1, y1, z1, r, g, b, a, SOLID_U0, SOLID_V1, nx, ny, nz);
		emitVertex(vc, pose, x2, y2, z2, r, g, b, a, SOLID_U1, SOLID_V1, nx, ny, nz);
		emitVertex(vc, pose, x3, y3, z3, r, g, b, a, SOLID_U1, SOLID_V0, nx, ny, nz);
	}

	private static void emitVertex(
		VertexConsumer vc,
		PoseStack.Pose pose,
		float x, float y, float z,
		int r, int g, int b, int a,
		float u, float v,
		float nx, float ny, float nz
	) {
		vc.addVertex(pose, x, y, z)
			.setColor(r, g, b, a)
			.setUv(u, v)
			.setOverlay(OverlayTexture.NO_OVERLAY)
			.setLight(FULL_BRIGHT)
			.setNormal(pose, nx, ny, nz);
	}
}
