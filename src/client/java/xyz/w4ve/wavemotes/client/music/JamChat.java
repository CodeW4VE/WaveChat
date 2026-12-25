package xyz.w4ve.wavemotes.client.music;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.WaveHttp;
import xyz.w4ve.wavemotes.client.WaveMotesConfig;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Talking inside a jam.
 *
 * <p>The point of naming a jam "metal" is having somewhere to talk about metal,
 * and a room where nobody can say anything is a playlist with extra steps. This
 * is the other half of the name.
 *
 * <p>Not the public chat and not a private message: it goes nowhere near the
 * game's chat, does not cross the bridge to Discord and does not reach the other
 * servers. What is said in a jam is for whoever is in the jam.
 *
 * <p>It <b>is</b> kept, once the jam has a name. That is what turns it into a
 * group: come back on Tuesday and what was said on Sunday is still there. A
 * thousand lines per group, oldest first out.
 *
 * <p>Messages are asked for from <b>the last one seen</b> rather than by time.
 * Clocks disagree between machines and a message arriving a second "in the past"
 * would be dropped for ever; a row that only ever counts up cannot.
 */
public final class JamChat {
	private JamChat() {}

	/** One line said in a room. */
	public record Line(String who, String text, long at) {}

	/** How often to ask while the room is open on screen. */
	public static final long POLL_MILLIS = 2500;
	private static final int KEEP = 200;

	private static final AtomicBoolean POLLING = new AtomicBoolean();
	private static volatile String room = "";
	private static volatile List<Line> lines = List.of();
	private static volatile int next;
	private static volatile long polledAt;
	private static volatile boolean gone;

	/** Everything said in the room being watched. */
	public static List<Line> lines() {
		return lines;
	}

	/** True if the room stopped existing while we were looking at it. */
	public static boolean gone() {
		return gone;
	}

	/**
	 * Starts watching a room, forgetting whatever was on screen before.
	 *
	 * <p>Switching rooms has to clear the lines: showing what was said in one
	 * place under the name of another is worse than showing nothing.
	 */
	public static void watch(String key) {
		if (room.equals(key)) {
			return;
		}
		room = key == null ? "" : key;
		lines = List.of();
		next = 0;
		markedAt = 0;
		polledAt = 0;
		gone = false;
	}

	/** Asks for anything new, if enough time has passed. Called while drawing. */
	public static void poll() {
		if (room.isEmpty() || System.currentTimeMillis() - polledAt < POLL_MILLIS) {
			return;
		}
		if (!POLLING.compareAndSet(false, true)) {
			return;
		}
		polledAt = System.currentTimeMillis();
		String asked = room;
		CompletableFuture.runAsync(() -> {
			try {
				String token = JamPresence.ensureToken();
				HttpRequest request = HttpRequest.newBuilder(URI.create(
								base() + "jam/chat?room=" + encode(asked) + "&since=" + next))
						.header("User-Agent", "WaveChat/" + WaveMotes.MOD_ID)
						.header("X-WaveChat-Token", token)
						.timeout(Duration.ofSeconds(15)).GET().build();
				HttpResponse<String> response = WaveHttp.send(
						request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
				if (response.statusCode() == 401) {
					JamPresence.forgetToken(token);
				}
				if (response.statusCode() != 200) {
					return;
				}
				// The room may have been switched while this was in flight, and
				// these lines belong to the old one.
				if (!asked.equals(room)) {
					return;
				}
				JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
				gone = json.has("gone") && json.get("gone").getAsBoolean();
				List<Line> grown = new ArrayList<>(lines);
				for (var element : json.getAsJsonArray("messages")) {
					JsonObject entry = element.getAsJsonObject();
					grown.add(new Line(entry.get("who").getAsString(),
							entry.get("text").getAsString(),
							entry.has("at") ? entry.get("at").getAsLong() : 0L));
				}
				while (grown.size() > KEEP) {
					grown.remove(0);
				}
				lines = List.copyOf(grown);
				next = json.has("next") ? json.get("next").getAsInt() : next;
			} catch (Exception e) {
				WaveMotes.LOGGER.debug("[WaveChat] jam chat: {}", e.toString());
			} finally {
				POLLING.set(false);
			}
		});
	}

	/**
	 * Says something in the room.
	 *
	 * <p>The line is not shown until the server has it. Showing it straight away
	 * and taking it back if the send failed is a worse lie than a moment's wait,
	 * and the wait is one poll.
	 */
	public static void say(String key, String text, java.util.function.Consumer<String> failed) {
		String body = text == null ? "" : text.strip();
		if (key == null || key.isEmpty() || body.isEmpty()) {
			return;
		}
		CompletableFuture.runAsync(() -> {
			try {
				var mc = net.minecraft.client.Minecraft.getInstance();
				String form = "room=" + encode(key) + "&text=" + encode(body);
				String token = JamPresence.token();
				if (!token.isEmpty()) {
					form += "&token=" + encode(token);
				} else {
					var user = mc.getUser();
					String serverId=xyz.w4ve.wavemotes.client.upload.Proof.mojangServerId();
					mc.getMinecraftSessionService().joinServer(
							user.getProfileId(), user.getAccessToken(), serverId);
					form += "&username=" + encode(user.getName())
							+ "&serverId=" + encode(serverId);
				}
				HttpRequest request = HttpRequest.newBuilder(URI.create(base() + "jam/say"))
						.header("Content-Type", "application/x-www-form-urlencoded")
						.header("User-Agent", "WaveChat/" + WaveMotes.MOD_ID)
						.timeout(Duration.ofSeconds(20))
						.POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
						.build();
				HttpResponse<String> response = WaveHttp.send(
						request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
				if (response.statusCode() != 200) {
					failed.accept(response.body() == null ? "HTTP " + response.statusCode()
							: response.body().strip());
					return;
				}
				// Asked for at once instead of on the next beat, so your own line
				// appears while you are still looking at where you typed it.
				polledAt = 0;
			} catch (Exception e) {
				failed.accept(e.getMessage() == null ? e.toString() : e.getMessage());
			}
		});
	}

	/**
	 * Says how far this person has read, so the unread count means something.
	 *
	 * <p>Sent when the room is open and there is something new in it, not on
	 * every poll: marking as read what you have not been shown yet is how a badge
	 * becomes a lie.
	 */
	public static void markRead(String key) {
		if (key == null || key.isEmpty() || next <= 0 || next == markedAt) {
			return;
		}
		markedAt = next;
		int upTo = next;
		CompletableFuture.runAsync(() -> {
			try {
				String form = "room=" + encode(key) + "&at=" + upTo;
				String token = JamPresence.token();
				if (token.isEmpty()) {
					// Without the short token this would mean bothering Mojang for a
					// read receipt, which is not worth anybody's time.
					return;
				}
				form += "&token=" + encode(token);
				HttpRequest request = HttpRequest.newBuilder(URI.create(base() + "jam/seen"))
						.header("Content-Type", "application/x-www-form-urlencoded")
						.header("User-Agent", "WaveChat/" + WaveMotes.MOD_ID)
						.timeout(Duration.ofSeconds(15))
						.POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
						.build();
				WaveHttp.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
			} catch (Exception e) {
				WaveMotes.LOGGER.debug("[WaveChat] could not mark read: {}", e.toString());
			}
		});
	}

	private static volatile int markedAt;

	/** Names the jam, or clears the name when given nothing. */
	public static void name(String key, String name, java.util.function.Consumer<String> failed) {
		CompletableFuture.runAsync(() -> {
			try {
				var mc = net.minecraft.client.Minecraft.getInstance();
				var user = mc.getUser();
				String serverId=xyz.w4ve.wavemotes.client.upload.Proof.mojangServerId();
				mc.getMinecraftSessionService().joinServer(
						user.getProfileId(), user.getAccessToken(), serverId);
				String form = "username=" + encode(user.getName())
						+ "&serverId=" + encode(serverId)
						+ "&room=" + encode(key)
						+ "&name=" + encode(name == null ? "" : name.strip());
				HttpRequest request = HttpRequest.newBuilder(URI.create(base() + "jam/name"))
						.header("Content-Type", "application/x-www-form-urlencoded")
						.header("User-Agent", "WaveChat/" + WaveMotes.MOD_ID)
						.timeout(Duration.ofSeconds(20))
						.POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
						.build();
				HttpResponse<String> response = WaveHttp.send(
						request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
				if (response.statusCode() != 200) {
					failed.accept(response.body() == null ? "HTTP " + response.statusCode()
							: response.body().strip());
					return;
				}
				JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
				JamPresence.nameIs(json.get("name").getAsString());
				JamDirectory.reload();
			} catch (Exception e) {
				failed.accept(e.getMessage() == null ? e.toString() : e.getMessage());
			}
		});
	}

	private static String base() {
		String url;
		try {
			url = xyz.w4ve.wavemotes.client.hub.Hubs.music();
		} catch (Throwable outsideTheGame) {
			url = WaveMotesConfig.DEFAULT_MUSIC_URL;
		}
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
