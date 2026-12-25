package xyz.w4ve.wavemotes.client;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/**
 * OPTIONAL Mod Menu integration: puts the settings button (the cog) on the
 * mod entry inside Mod Menu, opening {@link ConfigScreen}.
 *
 * Mod Menu is only {@code modCompileOnly}: it is neither bundled nor a runtime
 * dependency. This "modmenu" entrypoint is loaded by Mod Menu and nothing else;
 * if the player does not have it, Fabric ignores it and nothing happens.
 */
public class ModMenuIntegration implements ModMenuApi {
	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return ConfigScreen::new;
	}
}
