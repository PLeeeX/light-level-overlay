package com.lightoverlay.client.mixin;

import com.lightoverlay.client.LightOverlayClientMod;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Intercepts the configured modifier + key combination (default: Alt+L) before vanilla
 * keybind handling so toggling the overlay never accidentally opens the Advancements screen.
 */
@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerToggleMixin {
	@Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
	private void lightoverlay$onKeyPress(long window, int action, KeyEvent event, CallbackInfo ci) {
		if (LightOverlayClientMod.onRawKeyPress(action, event)) {
			ci.cancel();
		}
	}
}
