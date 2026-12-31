package com.lightoverlay.client.modmenu;

import com.lightoverlay.client.ui.LightOverlayConfigScreen;
import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/**
 * Optional Mod Menu integration providing direct access to mode switching and overlay settings.
 */
public final class LightOverlayModMenuIntegration implements ModMenuApi {
	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return LightOverlayConfigScreen::new;
	}
}
