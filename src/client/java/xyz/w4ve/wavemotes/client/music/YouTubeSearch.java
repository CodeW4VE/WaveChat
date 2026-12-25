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

/**
 * Searching YouTube in one HTTP request, the way a music bot does it.
 *
 * <p>Searching used to mean starting {@code yt-dlp}, and that is a 40 MB
 * self-contained binary that unpacks itself before it does anything: measured
 * here, 0.67 s of the 1.84 s a search took went on starting it, every single
 * time. This asks the same question over the same interface the site itself
 * uses ({@code youtubei/v1/search}) and comes back in a few hundred
 * milliseconds, which is the difference between "it is thinking" and "it is
 * there".
 *
 * <p><b>This only ever searches.</b> Bringing the audio in is still yt-dlp's
 * job, and that is on purpose: the formats, the signatures and the throttling
 * are exactly the moving parts nobody should reimplement. A search is a title,
 * a length and an id, and those have looked the same for years.
 *
 * <p>If YouTube changes its answer, nothing breaks: this returns nothing and
 * whoever asked falls back to yt-dlp. That is the whole reason it is a separate
 * class and not a replacement.
 */
public final class YouTubeSearch {
	private YouTubeSearch() {}

	private static final String ENDPOINT =
			"https://www.youtube.com/youtubei/v1/search?prettyPrint=false";

	/**
	 * The client the site announces itself as. It is sent because the endpoint
	 * refuses to answer without it, not to pretend to be anybody: the request
	 * carries no account, no cookie and nothing that identifies the person.
	 */
	private static final String CONTEXT =
			"{\"context\":{\"client\":{\"clientName\":\"WEB\","
			+ "\"clientVersion\":\"2.20240401.00\",\"hl\":\"en\",\"gl\":\"US\"}},\"query\":";

	/**
	 * "Videos only", the same filter as the button on the site.
	 *
	 * <p>Worth its unreadability: it takes the answer from 634 KB to 436 KB
	 * (measured) by leaving out channels, playlists and the shelves of things
	 * nobody asked for, and none of that could ever be played anyway.
	 */
	private static final String VIDEOS_ONLY = ",\"params\":\"EgIQAQ%3D%3D\"";

	private static final String BROWSER_UA =
			"Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
			+ "(KHTML, like Gecko) Chrome/124.0 Safari/537.36";

	private static volatile long warmedAt;

	/** A search is worth waiting a moment for, never a minute. */
	private static final Duration TIMEOUT = Duration.ofSeconds(12);

	/**
	 * What YouTube answers for these words, at most {@code limit} of them.
	 *
	 * @return the results, or an empty list if the answer could not be read
	 */
	public static List<Track> search(String query, int limit) throws Exception {
		String text = query == null ? "" : query.trim();
		if (text.isEmpty()) {
			return List.of();
		}
		String body = CONTEXT + quote(text) + VIDEOS_ONLY + "}";
		HttpRequest request = HttpRequest.newBuilder(URI.create(ENDPOINT))
				.header("Content-Type", "application/json")
				.header("User-Agent", BROWSER_UA)
				.header("Accept-Language", "en-US,en;q=0.9")
				.timeout(TIMEOUT)
				.POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
				.build();
		HttpResponse<String> response = WaveHttp.send(
				request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		if (response.statusCode() != 200) {
			throw new IllegalStateException("HTTP " + response.statusCode());
		}
		return read(response.body(), limit);
	}

	/** Pulls the videos out of the answer. Package-private so a harness can feed it. */
	static List<Track> read(String json, int limit) {
		List<Track> found = new ArrayList<>();
		JsonObject root = JsonParser.parseString(json).getAsJsonObject();
		// The results hang off a tower of renderers. Every step is optional
		// because the shape changes with what YouTube feels like showing
		// (adverts, shelves, "people also watched"), and a missing step means
		// no results rather than a crash.
		JsonObject contents = object(root, "contents");
		JsonObject columns = object(contents, "twoColumnSearchResultsRenderer");
		JsonObject primary = object(columns, "primaryContents");
		JsonObject sections = object(primary, "sectionListRenderer");
		for (JsonElement section : array(sections, "contents")) {
			if (!section.isJsonObject()) {
				continue;
			}
			JsonObject items = object(section.getAsJsonObject(), "itemSectionRenderer");
			for (JsonElement item : array(items, "contents")) {
				if (!item.isJsonObject()) {
					continue;
				}
				JsonObject video = object(item.getAsJsonObject(), "videoRenderer");
				Track track = toTrack(video);
				if (track != null) {
					found.add(track);
				}
				if (found.size() >= limit) {
					return found;
				}
			}
		}
		return found;
	}

	private static Track toTrack(JsonObject video) {
		if (video == null) {
			return null;
		}
		String id = string(video, "videoId");
		if (id.isEmpty()) {
			return null;
		}
		String title = runs(object(video, "title"));
		String artist = runs(object(video, "ownerText"));
		if (artist.isEmpty()) {
			artist = runs(object(video, "longBylineText"));
		}
		// No length means a live stream or a premiere: there is no file to fetch
		// and no needle to move, so it does not belong in a list of songs.
		double seconds = seconds(simpleText(object(video, "lengthText")));
		if (seconds <= 0) {
			return null;
		}
		return new Track(id, title.isEmpty() ? id : title, artist, null, seconds);
	}

	/** Turns "9:15" or "1:02:33" into seconds. Anything else is zero. */
	static double seconds(String text) {
		if (text == null || text.isBlank()) {
			return 0;
		}
		String[] parts = text.strip().split(":");
		double total = 0;
		for (String part : parts) {
			String digits = part.replaceAll("[^0-9]", "");
			if (digits.isEmpty()) {
				return 0;
			}
			total = total * 60 + Long.parseLong(digits);
		}
		return total;
	}

	/** Text that arrives split into pieces, joined back together. */
	private static String runs(JsonObject holder) {
		if (holder == null) {
			return "";
		}
		StringBuilder text = new StringBuilder();
		for (JsonElement run : array(holder, "runs")) {
			if (run.isJsonObject()) {
				text.append(string(run.getAsJsonObject(), "text"));
			}
		}
		return text.toString();
	}

	private static String simpleText(JsonObject holder) {
		return holder == null ? "" : string(holder, "simpleText");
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

	/** A JSON string, escaped by hand so the body stays one plain concatenation. */
	private static String quote(String text) {
		StringBuilder out = new StringBuilder(text.length() + 2).append('"');
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			switch (c) {
				case '"' -> out.append("\\\"");
				case '\\' -> out.append("\\\\");
				case '\n', '\r', '\t' -> out.append(' ');
				default -> {
					if (c < 0x20) {
						out.append(' ');
					} else {
						out.append(c);
					}
				}
			}
		}
		return out.append('"').toString();
	}

	/**
	 * The same search, asked of YouTube Music instead of YouTube.
	 *
	 * <p>Asked for after seeing what plain search returns: music videos, live
	 * versions, and reuploads with the swearing cut out. YouTube Music only ever
	 * answers with <b>songs</b> — the auto-generated "Provided to YouTube by…"
	 * uploads that labels put there themselves, which are the album masters, are
	 * not censored and are not a video with an intro before the music starts.
	 *
	 * <p>Same endpoint, same lack of an account: only the client it announces
	 * itself as changes, and a filter that says "songs, not videos".
	 */
	public static List<Track> songs(String query, int limit) throws Exception {
		String text = query == null ? "" : query.trim();
		if (text.isEmpty()) {
			return List.of();
		}
		String body = MUSIC_CONTEXT + quote(text) + SONGS_ONLY + "}";
		HttpRequest request = HttpRequest.newBuilder(URI.create(MUSIC_ENDPOINT))
				.header("Content-Type", "application/json")
				.header("User-Agent", BROWSER_UA)
				.header("Origin", "https://music.youtube.com")
				.header("Accept-Language", "en-US,en;q=0.9")
				.timeout(TIMEOUT)
				.POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
				.build();
		HttpResponse<String> response = WaveHttp.send(
				request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		if (response.statusCode() != 200) {
			throw new IllegalStateException("HTTP " + response.statusCode());
		}
		return readSongs(response.body(), limit);
	}

	private static final String MUSIC_ENDPOINT =
			"https://music.youtube.com/youtubei/v1/search?prettyPrint=false";
	private static final String MUSIC_CONTEXT =
			"{\"context\":{\"client\":{\"clientName\":\"WEB_REMIX\","
			+ "\"clientVersion\":\"1.20240401.01.00\",\"hl\":\"en\",\"gl\":\"US\"}},"
			+ "\"query\":";
	/** "Songs", which is the filter that leaves the video clips out. */
	private static final String SONGS_ONLY =
			",\"params\":\"EgWKAQIIAWoKEAoQAxAEEAkQBQ%3D%3D\"";

	/**
	 * Reads the answer from YouTube Music.
	 *
	 * <p>Walked rather than followed by path: this answer nests song rows several
	 * renderers deep and the depth is not stable, while the row itself has been
	 * the same shape for years. Looking for the row wherever it is survives the
	 * shelves and headers moving around.
	 */
	static List<Track> readSongs(String json, int limit) {
		List<JsonObject> rows = new ArrayList<>();
		collect(JsonParser.parseString(json), "musicResponsiveListItemRenderer", rows);
		List<Track> found = new ArrayList<>();
		for (JsonObject row : rows) {
			Track track = toSong(row);
			if (track != null) {
				found.add(track);
			}
			if (found.size() >= limit) {
				break;
			}
		}
		return found;
	}

	private static void collect(JsonElement element, String key, List<JsonObject> out) {
		if (element.isJsonObject()) {
			JsonObject object = element.getAsJsonObject();
			if (object.has(key) && object.get(key).isJsonObject()) {
				out.add(object.getAsJsonObject(key));
			}
			for (var entry : object.entrySet()) {
				collect(entry.getValue(), key, out);
			}
		} else if (element.isJsonArray()) {
			for (JsonElement child : element.getAsJsonArray()) {
				collect(child, key, out);
			}
		}
	}

	private static Track toSong(JsonObject row) {
		String id = firstVideoId(row);
		if (id == null || id.isEmpty()) {
			return null;
		}
		JsonArray columns = array(row, "flexColumns");
		if (columns.isEmpty()) {
			return null;
		}
		String title = columnText(columns.get(0));
		if (title.isEmpty()) {
			return null;
		}
		// The second column is "artist • album • length", which is more than the
		// plain search ever gives: the album comes free.
		String[] parts = columns.size() > 1 ? columnText(columns.get(1)).split(" • ") : new String[0];
		String artist = parts.length > 0 ? parts[0].trim() : "";
		double length = parts.length > 0 ? seconds(parts[parts.length - 1].trim()) : 0;
		if (length <= 0) {
			return null;
		}
		return new Track(id, title, artist, null, length);
	}

	private static String columnText(JsonElement column) {
		if (!column.isJsonObject()) {
			return "";
		}
		JsonObject holder = column.getAsJsonObject();
		// The song's name sits in a "flex" column and its length in a "fixed" one,
		// which are the same shape under two names. Reading only the first is what
		// left every track of an album with no length and no progress bar.
		JsonObject renderer = object(holder, "musicResponsiveListItemFlexColumnRenderer");
		if (renderer == null) {
			renderer = object(holder, "musicResponsiveListItemFixedColumnRenderer");
		}
		JsonObject text = object(renderer, "text");
		StringBuilder out = new StringBuilder();
		for (JsonElement run : array(text, "runs")) {
			if (run.isJsonObject()) {
				out.append(string(run.getAsJsonObject(), "text"));
			}
		}
		return out.toString();
	}

	/** The first videoId anywhere inside a row, which is the song it points at. */
	private static String firstVideoId(JsonElement element) {
		if (element.isJsonObject()) {
			JsonObject object = element.getAsJsonObject();
			if (object.has("videoId") && object.get("videoId").isJsonPrimitive()) {
				return object.get("videoId").getAsString();
			}
			for (var entry : object.entrySet()) {
				String found = firstVideoId(entry.getValue());
				if (found != null) {
					return found;
				}
			}
		} else if (element.isJsonArray()) {
			for (JsonElement child : element.getAsJsonArray()) {
				String found = firstVideoId(child);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	/** A record, as a list of songs waiting to be queued. */
	public record Album(String id, String title, String artist, int songs, String art) {

		/** Without a sleeve, which is how a YouTube playlist arrives. */
		public Album(String id, String title, String artist, int songs) {
			this(id, title, artist, songs, null);
		}
		/** Where the whole thing lives, which is what yt-dlp is handed. */
		public String url() {
			return "https://www.youtube.com/playlist?list=" + id;
		}
	}

	/** "Albums" on YouTube Music: records, not playlists somebody made. */
	private static final String ALBUMS_ONLY =
			",\"params\":\"EgWKAQIYAWoKEAoQAxAEEAkQBQ%3D%3D\"";
	private static final String MUSIC_BROWSE =
			"https://music.youtube.com/youtubei/v1/browse?prettyPrint=false";
	private static final java.util.regex.Pattern ALBUM_ID =
			java.util.regex.Pattern.compile("\"browseId\":\"(MPRE[A-Za-z0-9_-]+)\"");

	/**
	 * Records, from YouTube Music.
	 *
	 * <p>Faster than asking a music database and better than searching playlists:
	 * the artist is the artist, and — the part that matters most — <b>the songs
	 * come with the ids they play from</b>. A record found any other way is a
	 * list of names, each of which has to be looked up when its turn comes.
	 */
	public static List<Album> musicAlbums(String query, int limit) throws Exception {
		String body = MUSIC_CONTEXT + quote(query.trim()) + ALBUMS_ONLY + "}";
		String answer = postMusic(MUSIC_ENDPOINT, body);
		List<JsonObject> rows = new ArrayList<>();
		collect(JsonParser.parseString(answer), "musicResponsiveListItemRenderer", rows);
		// The ids come out of the raw text in the order they appear, which is the
		// order of the rows: digging each one out of its own tower of navigation
		// endpoints is more code for the same answer.
		java.util.regex.Matcher matcher = ALBUM_ID.matcher(answer);
		List<String> ids = new ArrayList<>();
		while (matcher.find()) {
			if (!ids.contains(matcher.group(1))) {
				ids.add(matcher.group(1));
			}
		}
		List<Album> found = new ArrayList<>();
		for (int i = 0; i < rows.size() && i < ids.size() && found.size() < limit; i++) {
			JsonArray columns = array(rows.get(i), "flexColumns");
			if (columns.isEmpty()) {
				continue;
			}
			String title = columnText(columns.get(0));
			if (title.isEmpty()) {
				continue;
			}
			// "Album • Radiohead • 2007": the kind, then who, then when.
			String detail = columns.size() > 1 ? columnText(columns.get(1)) : "";
			String[] parts = detail.split(" • ");
			StringBuilder by = new StringBuilder();
			for (int p = 1; p < parts.length; p++) {
				if (by.length() > 0) {
					by.append("  ·  ");
				}
				by.append(parts[p].trim());
			}
			// The sleeve comes with the answer, so there is nothing else to ask
			// anybody for: 226 pixels is the size drawn and then some.
			found.add(new Album(ids.get(i), title, by.toString(), 0,
					thumbnail(rows.get(i), 226)));
		}
		return found;
	}

	/** The songs of a record, with the ids that play them. */
	public static List<Track> albumTracks(String browseId, int limit) throws Exception {
		String body = MUSIC_CONTEXT.replace("\"query\":", "\"browseId\":")
				+ quote(browseId) + "}";
		String answer = postMusic(MUSIC_BROWSE, body);
		List<JsonObject> rows = new ArrayList<>();
		collect(JsonParser.parseString(answer), "musicResponsiveListItemRenderer", rows);
		List<Track> tracks = new ArrayList<>();
		for (JsonObject row : rows) {
			String id = firstVideoId(row);
			JsonArray columns = array(row, "flexColumns");
			if (id == null || id.isEmpty() || columns.isEmpty()) {
				continue;
			}
			String title = columnText(columns.get(0));
			if (title.isEmpty()) {
				continue;
			}
			// The length is in a column of its own on an album page, so the bar
			// and the time left are right from the first frame instead of after
			// the file has been read.
			double length = 0;
			for (JsonElement fixed : array(row, "fixedColumns")) {
				length = seconds(columnText(fixed).trim());
				if (length > 0) {
					break;
				}
			}
			if (length <= 0 && columns.size() > 1) {
				String[] parts = columnText(columns.get(1)).split(" • ");
				length = seconds(parts[parts.length - 1].trim());
			}
			// The artist is not repeated on every line of a record; the caller
			// fills it in from the record itself.
			tracks.add(new Track(id, title, "", null, length));
			if (tracks.size() >= limit) {
				break;
			}
		}
		return tracks;
	}

	/**
	 * The cover on a row, at about the size wanted.
	 *
	 * <p>YouTube Music offers the same picture at four sizes; the smallest one
	 * that is big enough is the one to take. Asking for 544 to draw it at 28
	 * would be four times the bytes for nothing.
	 */
	private static String thumbnail(JsonObject row, int wanted) {
		List<JsonObject> lists = new ArrayList<>();
		collectArrays(row, "thumbnails", lists);
		String best = null;
		int bestSize = Integer.MAX_VALUE;
		for (JsonObject entry : lists) {
			int width = entry.has("width") ? entry.get("width").getAsInt() : 0;
			String url = string(entry, "url");
			if (url.isEmpty() || width < wanted) {
				continue;
			}
			if (width < bestSize) {
				bestSize = width;
				best = url;
			}
		}
		if (best != null) {
			return best;
		}
		// Nothing that big: the largest there is beats none at all.
		for (JsonObject entry : lists) {
			String url = string(entry, "url");
			if (!url.isEmpty()) {
				best = url;
			}
		}
		return best;
	}

	private static void collectArrays(JsonElement element, String key, List<JsonObject> out) {
		if (element.isJsonObject()) {
			JsonObject object = element.getAsJsonObject();
			if (object.has(key) && object.get(key).isJsonArray()) {
				for (JsonElement child : object.getAsJsonArray(key)) {
					if (child.isJsonObject()) {
						out.add(child.getAsJsonObject());
					}
				}
			}
			for (var entry : object.entrySet()) {
				collectArrays(entry.getValue(), key, out);
			}
		} else if (element.isJsonArray()) {
			for (JsonElement child : element.getAsJsonArray()) {
				collectArrays(child, key, out);
			}
		}
	}

	/** True if this id is one of YouTube Music's records. */
	public static boolean isMusicAlbum(String id) {
		return id != null && id.startsWith("MPRE");
	}

	private static String postMusic(String endpoint, String body) throws Exception {
		HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint))
				.header("Content-Type", "application/json")
				.header("User-Agent", BROWSER_UA)
				.header("Origin", "https://music.youtube.com")
				.header("Accept-Language", "en-US,en;q=0.9")
				.timeout(TIMEOUT)
				.POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
				.build();
		HttpResponse<String> response = WaveHttp.send(
				request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		if (response.statusCode() != 200) {
			throw new IllegalStateException("HTTP " + response.statusCode());
		}
		return response.body();
	}

	/** "Playlists only", the other half of the filter above. */
	private static final String PLAYLISTS_ONLY = ",\"params\":\"EgIQAw%3D%3D\"";

	/** How many videos a playlist says it has, wherever YouTube hides that today. */
	private static final java.util.regex.Pattern COUNT =
			java.util.regex.Pattern.compile("^(\\d[\\d,.]*) videos?$");

	/**
	 * Records, not songs.
	 *
	 * <p>Albums used to work only if you already knew they did: you had to paste
	 * the link of a playlist, and nothing on screen said so. Now they are
	 * something you search for, which is the only way anybody was ever going to
	 * find out they exist.
	 */
	public static List<Album> albums(String query, int limit) throws Exception {
		String text = query == null ? "" : query.trim();
		if (text.isEmpty()) {
			return List.of();
		}
		String body = CONTEXT + quote(text) + PLAYLISTS_ONLY + "}";
		HttpRequest request = HttpRequest.newBuilder(URI.create(ENDPOINT))
				.header("Content-Type", "application/json")
				.header("User-Agent", BROWSER_UA)
				.header("Accept-Language", "en-US,en;q=0.9")
				.timeout(TIMEOUT)
				.POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
				.build();
		HttpResponse<String> response = WaveHttp.send(
				request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		if (response.statusCode() != 200) {
			throw new IllegalStateException("HTTP " + response.statusCode());
		}
		return readAlbums(response.body(), limit);
	}

	/** Pulls the playlists out of the answer. Package-private so a harness can feed it. */
	static List<Album> readAlbums(String json, int limit) {
		List<Album> found = new ArrayList<>();
		JsonObject root = JsonParser.parseString(json).getAsJsonObject();
		JsonObject sections = object(object(object(object(root, "contents"),
				"twoColumnSearchResultsRenderer"), "primaryContents"), "sectionListRenderer");
		for (JsonElement section : array(sections, "contents")) {
			if (!section.isJsonObject()) {
				continue;
			}
			JsonObject items = object(section.getAsJsonObject(), "itemSectionRenderer");
			for (JsonElement item : array(items, "contents")) {
				if (!item.isJsonObject()) {
					continue;
				}
				Album album = toAlbum(object(item.getAsJsonObject(), "lockupViewModel"));
				if (album != null) {
					found.add(album);
				}
				if (found.size() >= limit) {
					return found;
				}
			}
		}
		return found;
	}

	private static Album toAlbum(JsonObject lockup) {
		if (lockup == null) {
			return null;
		}
		String id = string(lockup, "contentId");
		if (id.isEmpty() || !string(lockup, "contentType").contains("PLAYLIST")) {
			return null;
		}
		JsonObject metadata = object(object(lockup, "metadata"), "lockupMetadataViewModel");
		String title = string(object(metadata, "title"), "content");
		if (title.isEmpty()) {
			return null;
		}
		String artist = "";
		JsonObject rows = object(object(metadata, "metadata"), "contentMetadataViewModel");
		outer:
		for (JsonElement row : array(rows, "metadataRows")) {
			if (!row.isJsonObject()) {
				continue;
			}
			for (JsonElement part : array(row.getAsJsonObject(), "metadataParts")) {
				if (!part.isJsonObject()) {
					continue;
				}
				String value = string(object(part.getAsJsonObject(), "text"), "content");
				// The first line is who made it; the ones after are the songs and
				// the word "Playlist", neither of which is a name.
				if (!value.isBlank() && !value.equalsIgnoreCase("Playlist")) {
					artist = value;
					break outer;
				}
			}
		}
		// How many songs is buried under four layers of view models that have been
		// renamed twice already, so it is looked for by shape ("14 videos") rather
		// than by path: the number is worth having and not worth a tower of nulls.
		return new Album(id, title, artist, countIn(lockup));
	}

	private static int countIn(JsonElement element) {
		if (element.isJsonPrimitive()) {
			var matcher = COUNT.matcher(element.getAsString().strip());
			if (matcher.matches()) {
				try {
					return Integer.parseInt(matcher.group(1).replaceAll("[,.]", ""));
				} catch (NumberFormatException ignored) {
					return 0;
				}
			}
			return 0;
		}
		if (element.isJsonObject()) {
			for (var entry : element.getAsJsonObject().entrySet()) {
				int found = countIn(entry.getValue());
				if (found > 0) {
					return found;
				}
			}
		} else if (element.isJsonArray()) {
			for (JsonElement child : element.getAsJsonArray()) {
				int found = countIn(child);
				if (found > 0) {
					return found;
				}
			}
		}
		return 0;
	}

	/**
	 * Opens the connection before anybody searches.
	 *
	 * <p>Measured here: the first search costs 1,7 s and the next ones 0,67 s,
	 * and the whole of that difference is the TLS handshake. Doing it while the
	 * screen is being opened, instead of while somebody is waiting, is a second
	 * off the search that matters most, which is the first one.
	 *
	 * <p>It asks for {@code generate_204}, an empty page meant for exactly this.
	 * Nothing is sent and nothing is searched.
	 */
	public static void warmUp() {
		// Switching tabs rebuilds the screen, and a handshake per tab press would
		// be knocking on YouTube's door for nothing: the connection stays open on
		// its own for a good while after the first one.
		long now = System.currentTimeMillis();
		if (now - warmedAt < 120_000) {
			return;
		}
		warmedAt = now;
		java.util.concurrent.CompletableFuture.runAsync(() -> {
			try {
				HttpRequest request = HttpRequest.newBuilder(
								URI.create("https://www.youtube.com/generate_204"))
						.header("User-Agent", BROWSER_UA)
						.timeout(Duration.ofSeconds(8))
						.GET().build();
				WaveHttp.send(request, HttpResponse.BodyHandlers.discarding());
			} catch (Exception ignored) {
				// A warm-up that fails costs a search its first second, nothing more.
			}
		});
	}

	/** Whether this is worth trying at all: a link is not a search. */
	public static boolean isSearchable(String text) {
		String clean = text == null ? "" : text.trim();
		return !clean.isEmpty()
				&& !clean.startsWith("http://") && !clean.startsWith("https://");
	}
}
