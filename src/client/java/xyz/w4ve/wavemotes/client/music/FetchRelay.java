package xyz.w4ve.wavemotes.client.music;

import com.google.gson.JsonObject;

import net.minecraft.client.Minecraft;

import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.WaveHttp;
import xyz.w4ve.wavemotes.client.WaveMotesConfig;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Asking somebody else to fetch a song you cannot.
 *
 * <p>YouTube decides, connection by connection, who it will serve. Most people
 * it serves; some it answers "confirm you are not a bot" and there is nothing
 * that person can do about it. That used to mean they could listen to whatever
 * others had added and never add anything themselves, which on a server where
 * the music is the point is most of the feature missing.
 *
 * <p>But somebody else on the server almost certainly <b>can</b> fetch it, and
 * there is already a heartbeat going past every couple of seconds. So the
 * request is left with the server as a note, and the next client that says it
 * can fetch picks it up, downloads it and shares it the way anybody sharing a
 * song does. The person who asked is meanwhile retrying the server, and finds it
 * there a few seconds later.
 *
 * <p>Nothing is done behind anybody's back: a client only helps after its player
 * said yes ({@link #helps()}), the server is not even told it could otherwise,
 * and it only ever happens for a song a player on this server asked for.
 */
public final class FetchRelay {
	private FetchRelay() {}

	private static final AtomicBoolean WORKING = new AtomicBoolean();

	/** True only if this player said yes to downloading songs for others. */
	public static boolean helps() {
		return "yes".equals(WaveMotesConfig.get().musicHelpOthers);
	}

	/** True until the player has answered, and only where the answer matters. */
	public static boolean shouldAsk() {
		String answer = WaveMotesConfig.get().musicHelpOthers;
		return !"yes".equals(answer) && !"no".equals(answer)
				&& xyz.w4ve.wavemotes.client.hub.Hubs.musicCache() && LocalFetch.available();
	}

	public static void answer(boolean yes) {
		WaveMotesConfig cfg = WaveMotesConfig.get();
		cfg.musicHelpOthers = yes ? "yes" : "no";
		cfg.save();
	}

	/**
	 * Leaves the note. Called when this computer has been turned away by YouTube.
	 *
	 * @param query what to search for, so the helper looks for the same thing
	 */
	public static void ask(Track track, String query) {
		if (track == null || track.id() == null || track.id().isEmpty()) {
			return;
		}
		CompletableFuture.runAsync(() -> {
			try {
				String form = "id=" + encode(MusicService.safeName(track.id()))
						+ "&query=" + encode(query)
						+ "&title=" + encode(track.title());
				String token = JamPresence.token();
				if (!token.isEmpty()) {
					form += "&token=" + encode(token);
				} else {
					Minecraft mc = Minecraft.getInstance();
					var user = mc.getUser();
					String serverId=xyz.w4ve.wavemotes.client.upload.Proof.mojangServerId();
					mc.getMinecraftSessionService().joinServer(
							user.getProfileId(), user.getAccessToken(), serverId);
					form += "&username=" + encode(user.getName())
							+ "&serverId=" + encode(serverId);
				}
				HttpRequest request = HttpRequest.newBuilder(URI.create(base() + "want"))
						.header("Content-Type", "application/x-www-form-urlencoded")
						.header("User-Agent", "WaveChat/" + WaveMotes.MOD_ID)
						.timeout(Duration.ofSeconds(20))
						.POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
						.build();
				WaveHttp.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
				WaveMotes.LOGGER.info("[WaveChat] asked the server for somebody to add {}",
						track.title());
			} catch (Exception e) {
				WaveMotes.LOGGER.debug("[WaveChat] could not leave the request: {}",
						e.toString());
			}
		});
	}

	/**
	 * Does a favour handed over in a heartbeat: fetch this and share it.
	 *
	 * <p>One at a time and quietly. Nothing plays, nothing is said, and a failure
	 * is not worth reporting: the person waiting is retrying the server and will
	 * be told by their own client if it never turns up.
	 */
	public static void take(JsonObject job) {
		if (!helps() || !LocalFetch.available() || !WORKING.compareAndSet(false, true)) {
			return;
		}
		String id = job.has("id") ? job.get("id").getAsString() : "";
		String query = job.has("query") ? job.get("query").getAsString() : id;
		String title = job.has("title") ? job.get("title").getAsString() : id;
		String who = job.has("by") ? job.get("by").getAsString() : "somebody";
		CompletableFuture.runAsync(() -> {
			try {
				WaveMotes.LOGGER.info("[WaveChat] fetching {} for {}, who cannot", title, who);
				Path here = MusicService.cached(id);
				if (here != null) {
					MusicService.shareCached(new Track(id, title, "", null, 0), here);
					return;
				}
				MusicService.prepare(new Track(id, title, "", null, 0));
			} catch (Exception e) {
				WaveMotes.LOGGER.debug("[WaveChat] the favour did not work out: {}",
						e.toString());
			} finally {
				WORKING.set(false);
			}
		});
	}

	private static String base() {
		String url = xyz.w4ve.wavemotes.client.hub.Hubs.music();
		return url.endsWith("/") ? url : url + "/";
	}

	private static String encode(String value) {
		return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
	}

	private static String randomServerId() {
		byte[] bytes = new byte[20];
		new java.security.SecureRandom().nextBytes(bytes);
		StringBuilder out = new StringBuilder(40);
		for (byte b : bytes) {
			out.append(String.format("%02x", b & 0xFF));
		}
		return out.toString();
	}
}
