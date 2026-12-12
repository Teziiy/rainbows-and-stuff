package com.rainbows.client;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/** Adds a settings button to the mod's entry in Mod Menu (only loaded when Mod Menu is installed). */
public final class RainbowsModMenu implements ModMenuApi {
	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return RainbowsSettingsScreen::new;
	}
}
