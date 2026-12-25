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
 * What everybody is listening to right now, so you can join any of it.
 *
 * <p>The heartbeat that already says "still on this one" is what makes this
 * possible: the server groups whoever has the needle in the same place on the
 * same track, so <b>two people listening together are one jam and two people
 * listening to the same song on their own are two</b>. That difference is the
 * whole reason this exists: being able to pick between them.
 *
 * <p>Nothing is invented here. A jam is a track plus an instant, exactly like an
 * invitation in the chat, so joining one from this list and joining one from a
 * message are literally the same thing.
 */
public final class JamDirectory {
	private JamDirectory() {}

	/** One listening session: what is on, who is on it, and from when. */
	public record Jam(String key, String name, String id, long epoch, String title,
			String artist, String artUrl, List<String> listeners, long since, int chat) {

		/** What to call it: its name if it has one, otherwise what is playing. */
		public String label() {
			return name == null || name.isBlank() ? title : name;
		}

		public boolean named() {
			return name != null && !name.isBlank();
		}

		/** The track, as the player wants it. The length is not known from here. */
		public Track asTrack() {
			return new Track(id, title, artist, artUrl == null || artUrl.isBlank()
					? null : artUrl, 0);
		}
	}

	private static final AtomicBoolean LOADING = new AtomicBoolean();
	private static volatile List<Jam> jams = List.of();
	private static volatile long fetchedAt;
	private static volatile String error = "";

	/** The last list we were given. Empty until the first answer arrives. */
	public static List<Jam> jams() {
		return jams;
	}

	public static String error() {
		return error;
	}

	public static long fetchedAt() {
		return fetchedAt;
	}

	/**
	 * Asks again if the list is older than this many milliseconds.
	 *
	 * <p>Called from a screen while it is being drawn, which is why it does
	 * nothing almost every time: a list of who is listening does not need to be
	 * newer than the heartbeat that feeds it.
	 */
	public static void refresh(long staleMillis) {
		if (System.currentTimeMillis() - fetchedAt < staleMillis) {
			return;
		}
		reload();
	}

	/** Asks now, whatever the age of the list. */
	public static void reload() {
		if (!LOADING.compareAndSet(false, true)) {
			return;
		}
		CompletableFuture.runAsync(() -> {
			try {
				HttpRequest request = HttpRequest.newBuilder(URI.create(base() + "jams"))
						.header("User-Agent", "WaveChat/" + WaveMotes.MOD_ID)
						.timeout(Duration.ofSeconds(15)).GET().build();
				HttpResponse<String> response = WaveHttp.send(
						request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
				if (response.statusCode() != 200) {
					throw new IllegalStateException("HTTP " + response.statusCode());
				}
				jams = parse(response.body());
				error = "";
			} catch (Exception e) {
				error = e.getMessage() == null ? e.toString() : e.getMessage();
				WaveMotes.LOGGER.debug("[WaveChat] could not read the jams: {}", e.toString());
			} finally {
				fetchedAt = System.currentTimeMillis();
				LOADING.set(false);
			}
		});
	}

	/** Puts a list in place without asking the server. Only for the harness. */
	public static void seed(List<Jam> given) {
		jams = List.copyOf(given);
		fetchedAt = System.currentTimeMillis();
	}

	/**
	 * A group you belong to, whether or not anybody is in it right now.
	 *
	 * <p>This is the half that makes a named jam worth naming: the live list only
	 * shows what is happening this second, and a group is a place you go back to.
	 *
	 * @param here  who is in it at this moment, empty when it is asleep
	 * @param title what is playing in it now, empty when nothing is
	 */
	public record Group(String key, String name, List<String> members, long active,
			int unread, List<String> here, String title) {

		public boolean live() {
			return !here.isEmpty();
		}
	}

	private static final AtomicBoolean LOADING_GROUPS = new AtomicBoolean();
	private static volatile List<Group> groups = List.of();
	private static volatile long groupsAt;

	/** The groups this player belongs to. Empty until the first answer. */
	public static List<Group> groups() {
		return groups;
	}

	/** Asks again if the list is older than this. Called while drawing. */
	public static void refreshGroups(String player, long staleMillis) {
		if (System.currentTimeMillis() - groupsAt < staleMillis) {
			return;
		}
		reloadGroups(player);
	}

	public static void reloadGroups(String player) {
		if (player == null || player.isBlank() || !LOADING_GROUPS.compareAndSet(false, true)) {
			return;
		}
		CompletableFuture.runAsync(() -> {
			try {
				// Your own groups only: the hub answers by the token, whatever
				// name is in the address.
				String token = JamPresence.ensureToken();
				HttpRequest request = HttpRequest.newBuilder(URI.create(
								base() + "groups?name=" + encode(player)))
						.header("User-Agent", "WaveChat/" + WaveMotes.MOD_ID)
						.header("X-WaveChat-Token", token)
						.timeout(Duration.ofSeconds(15)).GET().build();
				HttpResponse<String> response = WaveHttp.send(
						request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
				if (response.statusCode() == 401) {
					JamPresence.forgetToken(token);
				}
				if (response.statusCode() != 200) {
					throw new IllegalStateException("HTTP " + response.statusCode());
				}
				List<Group> found = new ArrayList<>();
				for (var element : JsonParser.parseString(response.body()).getAsJsonObject()
						.getAsJsonArray("groups")) {
					JsonObject entry = element.getAsJsonObject();
					found.add(new Group(string(entry, "key"), string(entry, "name"),
							names(entry, "members"),
							entry.has("active") ? entry.get("active").getAsLong() : 0L,
							entry.has("unread") ? entry.get("unread").getAsInt() : 0,
							names(entry, "here"), string(entry, "title")));
				}
				groups = List.copyOf(found);
			} catch (Exception e) {
				WaveMotes.LOGGER.debug("[WaveChat] could not read the groups: {}", e.toString());
			} finally {
				groupsAt = System.currentTimeMillis();
				LOADING_GROUPS.set(false);
			}
		});
	}

	private static List<String> names(JsonObject entry, String key) {
		List<String> out = new ArrayList<>();
		if (entry.has(key) && entry.get(key).isJsonArray()) {
			for (var element : entry.getAsJsonArray(key)) {
				out.add(element.getAsString());
			}
		}
		return List.copyOf(out);
	}

	/** A jam by its key, or null if it is gone. */
	public static Jam byKey(String key) {
		if (key == null || key.isEmpty()) {
			return null;
		}
		for (Jam jam : jams) {
			if (key.equals(jam.key())) {
				return jam;
			}
		}
		return null;
	}

	/**
	 * What this person is listening to, or null if they are not.
	 *
	 * <p>Works from the same list the Jams tab draws, so it costs nothing extra,
	 * and it works <b>across servers</b> for free: the heartbeat behind it talks
	 * to our backend and not to any Minecraft server, so somebody playing on cmp2
	 * shows up here the same as somebody standing next to you.
	 *
	 * <p>Matched by name because that is what the heartbeat carries. Names are
	 * unique among people who can be here at all, since the backend only takes a
	 * beat from somebody Mojang vouched for and the whitelist knows.
	 */
	public static Jam listeningTo(String player) {
		if (player == null || player.isBlank()) {
			return null;
		}
		for (Jam jam : jams) {
			for (String who : jam.listeners()) {
				if (who.equalsIgnoreCase(player)) {
					return jam;
				}
			}
		}
		return null;
	}

	/**
	 * The numbers: what has been played here and by whom.
	 *
	 * <p>Deliberately raw. This is kept because it is worth keeping (the yearly
	 * wrapped of the server lives off exactly this kind of thing), not because
	 * anybody needs a screen for it, so it arrives as text and is shown wherever
	 * it is asked for.
	 */
	public static String stats(String player) throws Exception {
		String url = base() + "stats?limit=5"
				+ (player == null || player.isBlank() ? "" : "&name=" + encode(player));
		HttpRequest request = HttpRequest.newBuilder(URI.create(url))
				.header("User-Agent", "WaveChat/" + WaveMotes.MOD_ID)
				.timeout(Duration.ofSeconds(20)).GET().build();
		HttpResponse<String> response = WaveHttp.send(
				request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		// 404: this hub keeps no music. Said in words, not as an internal error
		// asking the player to report it (seen on a hub with music off, 21-dic).
		if (response.statusCode() == 404) return null;
		if (response.statusCode() != 200) {
			throw new IllegalStateException("HTTP " + response.statusCode());
		}
		return response.body();
	}

	/**
	 * Reads the answer.
	 *
	 * <p>Public so the harness can hand it a made-up one: the shape of this JSON
	 * is an agreement with the backend, and an agreement nobody checks is one
	 * that breaks quietly.
	 */
	public static List<Jam> parse(String body) {
		List<Jam> found = new ArrayList<>();
		for (var element : JsonParser.parseString(body).getAsJsonObject()
				.getAsJsonArray("jams")) {
			JsonObject entry = element.getAsJsonObject();
			List<String> people = new ArrayList<>();
			for (var who : entry.getAsJsonArray("listeners")) {
				people.add(who.getAsString());
			}
			String art = string(entry, "art");
			found.add(new Jam(string(entry, "key"),
					string(entry, "name"),
					string(entry, "id"),
					entry.get("epoch").getAsLong(),
					string(entry, "title"),
					string(entry, "artist"),
					art.isEmpty() ? null : base() + art,
					List.copyOf(people),
					entry.has("since") ? entry.get("since").getAsLong() : 0L,
					entry.has("chat") ? entry.get("chat").getAsInt() : 0));
		}
		return List.copyOf(found);
	}

	private static String string(JsonObject object, String key) {
		return object.has(key) && !object.get(key).isJsonNull()
				? object.get(key).getAsString() : "";
	}

	private static String base() {
		String url;
		try {
			url = xyz.w4ve.wavemotes.client.hub.Hubs.music();
		} catch (Throwable outsideTheGame) {
			// No game means no config folder to read, and that is exactly the case
			// the harness runs in. The address is the same one anyway.
			url = WaveMotesConfig.DEFAULT_MUSIC_URL;
		}
		return url.endsWith("/") ? url : url + "/";
	}

	private static String encode(String value) {
		return URLEncoder.encode(value, StandardCharsets.UTF_8);
	}
}
