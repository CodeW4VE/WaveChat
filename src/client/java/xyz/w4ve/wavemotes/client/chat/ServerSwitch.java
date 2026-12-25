package xyz.w4ve.wavemotes.client.chat;

import xyz.w4ve.wavemotes.client.WaveMotesConfig;

/**
 * Whether a proxy server switch is going on right now (see ServerSwitchChatMixin), so chat is
 * kept instead of emptied. Only touched on the render thread.
 */
public final class ServerSwitch {
	private static boolean switching;

	private ServerSwitch() {}

	public static void begin() {
		switching = true;
	}

	public static void end() {
		switching = false;
	}

	/** True while switching servers and the player wants chat kept (the default). */
	public static boolean keepChat() {
		return switching && WaveMotesConfig.get().keepChatOnServerSwitch;
	}
}
