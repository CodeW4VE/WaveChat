package xyz.w4ve.wavemotes.client.hub;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.WaveChatScope;
import xyz.w4ve.wavemotes.server.HubAnnouncement;

/**
 * Hearing a server say where its WaveChat is.
 *
 * <p>The third way of finding one, and the only one that needs nothing of the
 * player and nothing of DNS: the server has the same jar installed and one
 * line in its config.
 *
 * <p>⚠️ <b>What arrives is a claim, not an instruction.</b> A server can say
 * any address it likes, so it is treated exactly like an address found any
 * other way: asked what it is, and believed only if what answers looks like a
 * WaveChat. The one thing that is not done is act on it directly.
 */
public final class HubListener {

	private HubListener() {}

	public static void register() {
		ClientPlayNetworking.registerGlobalReceiver(HubAnnouncement.TYPE,
				(payload, context) -> {
					String url = payload.url();
					String host = WaveChatScope.currentHost();
					Object connection = context.client().getConnection();
					if (host == null || url == null || url.isBlank()) {
						return;
					}
					// Off the main thread on purpose: this ends in an HTTPS
					// request, and doing that where the game ticks freezes it.
					Thread worker = new Thread(() -> {
						Hub hub = HubDirectory.ask(url.trim());
						if (hub == null) {
							WaveMotes.LOGGER.info("[WaveChat] {} says its WaveChat is "
									+ "at {}, and nothing answered there", host, url);
							return;
						}
						context.client().execute(() -> {
                            if (connection == context.client().getConnection() && host.equals(WaveChatScope.currentHost())
                                    && !NativeIdentity.announced()) {
                                HubDirectory.remember(host, hub);
                                Hubs.servicesChanged();
                            }
                        });
						WaveMotes.LOGGER.info("[WaveChat] {} told us: {}", host, hub);
					}, "wavechat-hub-announced");
					worker.setDaemon(true);
					worker.start();
				});
	}
}
