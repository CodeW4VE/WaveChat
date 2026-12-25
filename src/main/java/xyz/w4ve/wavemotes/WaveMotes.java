package xyz.w4ve.wavemotes;

import net.fabricmc.api.ModInitializer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Common entry point (client + server). For now it only starts up; the logic
 * lives on the client ({@code WaveMotesClient}).
 */
public class WaveMotes implements ModInitializer {
	public static final String MOD_ID = "wavechat";

	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		LOGGER.info("[WaveChat] initialised");
		// The same jar, dropped into a server, tells the clients that have it
		// where this server's WaveChat lives. Silent unless somebody sets that
		// up: see xyz.w4ve.wavemotes.server.ServerSide.
		xyz.w4ve.wavemotes.server.ServerSide.init();
	}
}
