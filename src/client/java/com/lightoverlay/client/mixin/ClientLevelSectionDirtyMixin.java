package com.lightoverlay.client.mixin;

import com.lightoverlay.client.cache.LightOverlayChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Invalidates affected chunk overlay caches immediately whenever a client chunk section
 * updates due to block changes or lighting changes (e.g. placing/breaking a torch).
 */
@Mixin(ClientLevel.class)
public abstract class ClientLevelSectionDirtyMixin {
	@Inject(method = "setSectionDirtyWithNeighbors", at = @At("TAIL"))
	private void lightoverlay$onSectionDirty(int sectionX, int sectionY, int sectionZ, CallbackInfo ci) {
		LightOverlayChunkCache.onSectionDirty(sectionX, sectionY, sectionZ);
	}
}
