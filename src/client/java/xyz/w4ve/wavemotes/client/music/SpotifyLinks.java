package xyz.w4ve.wavemotes.client.music;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import xyz.w4ve.wavemotes.client.WaveHttp;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Spotify links, read for what they say rather than what they play.
 *
 * <p>This is what the music bots on Discord actually do, and it is worth being
 * precise about because it looks like magic from outside: <b>the audio never
 * comes from Spotify</b>. Spotify will not hand a file to anything that is not
 * its own player. What a link gives is the good metadata — the real title, the
 * real artist, the running order of a record — and the audio is then found
 * elsewhere by those names. Paste a Spotify link, hear it from YouTube.
 *
 * <p>Why it is worth having anyway: searching "las copas" on YouTube returns
 * covers, live versions and someone's compilation, while a Spotify album is the
 * record, in order, with the names spelled the way the artist spelled them.
 *
 * <p>No account and no keys. The page behind the little embedded player carries
 * everything needed in a block of JSON, so there is nothing to register and
 * nothing to renew. If Spotify ever changes that page this returns nothing and
 * the link is treated as a search like any other.
 */
public final class SpotifyLinks {
	private SpotifyLinks() {}

	private static final Pattern LINK = Pattern.compile(
			"open\\.spotify\\.com/(?:intl-[a-z]{2}/)?(track|album|playlist)/([A-Za-z0-9]+)");
	private static final Pattern DATA = Pattern.compile(
			"<script id=\"__NEXT_DATA__\" type=\"application/json\">(.*?)</script>",
			Pattern.DOTALL);
	private static final String BROWSER_UA =
			"Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
			+ "(KHTML, like Gecko) Chrome/124.0 Safari/537.36";

	/** What a link turned out to be: one song, or a record and its songs. */
	public record Release(String kind, String title, List<Track> tracks) {
		public boolean single() {
			return "track".equals(kind);
		}
	}

	/** True if this is a Spotify link at all. */
	public static boolean is(String text) {
		return text != null && LINK.matcher(text).find();
	}

	/** True if the link is a whole record rather than one song. */
	public static boolean isAlbum(String text) {
		Matcher matcher = LINK.matcher(text == null ? "" : text);
		return matcher.find() && !"track".equals(matcher.group(1));
	}

	/**
	 * Reads a link.
	 *
	 * <p>The tracks come back with <b>no id</b>: a Spotify id is of no use for
	 * playing, so what is carried is the name, and the name is what gets looked
	 * up when it is time to actually hear it.
	 */
	public static Release read(String url) throws Exception {
		Matcher matcher = LINK.matcher(url == null ? "" : url);
		if (!matcher.find()) {
			return null;
		}
		String kind = matcher.group(1);
		String id = matcher.group(2);
		HttpRequest request = HttpRequest.newBuilder(URI.create(
						"https://open.spotify.com/embed/" + kind + "/" + id))
				.header("User-Agent", BROWSER_UA)
				.header("Accept-Language", "en-US,en;q=0.9")
				.timeout(Duration.ofSeconds(15))
				.GET().build();
		HttpResponse<String> response = WaveHttp.sendFollowing(
				request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		if (response.statusCode() != 200) {
			throw new IllegalStateException("HTTP " + response.statusCode());
		}
		return parse(response.body(), kind);
	}

	/** Pulls the release out of the page. Public so a harness can feed it one. */
	public static Release parse(String page, String kind) {
		Matcher matcher = DATA.matcher(page);
		if (!matcher.find()) {
			return null;
		}
		JsonObject entity = object(object(object(object(object(
				JsonParser.parseString(matcher.group(1)).getAsJsonObject(),
				"props"), "pageProps"), "state"), "data"), "entity");
		if (entity == null) {
			return null;
		}
		String title = string(entity, "title");
		List<Track> tracks = new ArrayList<>();
		if ("track".equals(kind)) {
			Track one = toTrack(entity);
			if (one != null) {
				tracks.add(one);
			}
			return new Release(kind, title, tracks);
		}
		for (JsonElement element : array(entity, "trackList")) {
			if (!element.isJsonObject()) {
				continue;
			}
			Track track = toTrack(element.getAsJsonObject());
			if (track != null) {
				tracks.add(track);
			}
		}
		return new Release(kind, title, tracks);
	}

	private static Track toTrack(JsonObject entry) {
		String title = string(entry, "title");
		if (title.isEmpty()) {
			return null;
		}
		// A song has its artist under "subtitle" in a list and under "artists" on
		// its own page. Both shapes turn up, so both are read.
		String artist = string(entry, "subtitle");
		if (artist.isEmpty()) {
			StringBuilder names = new StringBuilder();
			for (JsonElement element : array(entry, "artists")) {
				if (!element.isJsonObject()) {
					continue;
				}
				if (names.length() > 0) {
					names.append(", ");
				}
				names.append(string(element.getAsJsonObject(), "name"));
			}
			artist = names.toString();
		}
		double seconds = entry.has("duration") && entry.get("duration").isJsonPrimitive()
				? entry.get("duration").getAsLong() / 1000.0 : 0;
		// The id stays empty on purpose: this is not something that can be played
		// yet, it is a name to go looking for.
		return new Track("", title, artist, null, seconds);
	}

	/** What to type into a search to find this song somewhere it can be played. */
	public static String query(Track track) {
		String artist = track.artist() == null ? "" : track.artist();
		return artist.isBlank() ? track.title() : track.title() + " " + artist;
	}

	private static JsonObject object(JsonObject parent, String key) {
		if (parent == null || !parent.has(key) || !parent.get(key).isJsonObject()) {
			return null;
		}
		return parent.getAsJsonObject(key);
	}

	private static JsonArray array(JsonObject parent, String key) {
		if (parent == null || !parent.has(key) || !parent.get(key).isJsonArray()) {
			return new JsonArray();
		}
		return parent.getAsJsonArray(key);
	}

	private static String string(JsonObject parent, String key) {
		return parent != null && parent.has(key) && parent.get(key).isJsonPrimitive()
				? parent.get(key).getAsString() : "";
	}
}
