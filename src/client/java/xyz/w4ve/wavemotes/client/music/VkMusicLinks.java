package xyz.w4ve.wavemotes.client.music;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import xyz.w4ve.wavemotes.client.WaveHttp;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Public VK playlist metadata. Audio is resolved by name through the existing queue. */
public final class VkMusicLinks {

	private VkMusicLinks() {}
	private static final int MAX_TRACKS = 2000;
	private static final Pattern PLAYLIST = Pattern.compile(
			"(?:/music/(?:playlist/|album/?)(-?\\d+)_(\\d+)|/audio_playlist(-?\\d+)_(\\d+))"
			+ "(?:_([A-Za-z0-9]+))?/?");
	private static final String USER_AGENT = "Mozilla/5.0 (X11; Linux x86_64) "
			+ "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36";

	public record Target(String owner, String playlist, String accessHash) {}
	public record Release(String title, List<Track> tracks, int total) {
		public boolean partial() { return total > tracks.size(); }
	}
	public static final class UnavailableException extends IOException {
		public UnavailableException() { super("VK Music playlist is not publicly available"); }
	}

	/** Host validation also prevents unrelated URLs from being sent to VK. */
	public static boolean is(String text) {
		URI uri = uri(text);
		if (uri == null || uri.getUserInfo() != null || uri.getPort() != -1) return false;
		String host = uri.getHost();
		return host != null && switch (host.toLowerCase(Locale.ROOT)) {
			case "vk.com", "www.vk.com", "m.vk.com", "vk.ru", "www.vk.ru", "m.vk.ru" -> true;
			default -> false;
		};
	}

	public static Target target(String text) {
		if (!is(text)) return null;
		URI uri = uri(text);
		String path = uri.getPath();
		String hash = "";
		try {
			for (String pair : (uri.getRawQuery() == null ? "" : uri.getRawQuery()).split("&")) {
				String[] parts = pair.split("=", 2);
				if (parts.length != 2) continue;
				String value = URLDecoder.decode(parts[1], StandardCharsets.UTF_8);
				if (parts[0].equals("z") || parts[0].equals("act")) {
					if (value.startsWith("audio_playlist")) {
						String[] nested = value.split("/", 3);
						path = "/" + nested[0];
						if (nested.length > 1 && nested[1].matches("[A-Za-z0-9]+")) hash = nested[1];
					}
				}
				if (parts[0].equals("access_hash") || parts[0].equals("access_key")) hash = value;
			}
		} catch (IllegalArgumentException e) { return null; }
		var match = PLAYLIST.matcher(path);
		if (!match.matches() || !hash.matches("[A-Za-z0-9]*")) return null;
		return new Target(match.group(1) != null ? match.group(1) : match.group(3),
				match.group(2) != null ? match.group(2) : match.group(4),
				match.group(5) == null ? hash : match.group(5));
	}

	public static Release read(String url) throws Exception {
		Target target = target(url);
		if (target == null) throw new IllegalArgumentException("Use a VK Music playlist link");
		List<Track> tracks = new ArrayList<>();
		String title = "";
		int total = 0;
		int offset = 0;
		while (tracks.size() < MAX_TRACKS) {
			String form = "act=load_section&al=1&type=playlist&is_loading_all=1&owner_id="
					+ target.owner() + "&playlist_id=" + target.playlist() + "&offset=" + offset
					+ "&access_hash=" + URLEncoder.encode(target.accessHash(), StandardCharsets.UTF_8);
			HttpRequest request = HttpRequest.newBuilder(URI.create("https://vk.com/al_audio.php"))
					.header("User-Agent", USER_AGENT)
					.header("Referer", "https://vk.com/music")
					.header("X-Requested-With", "XMLHttpRequest")
					.header("Content-Type", "application/x-www-form-urlencoded")
					.timeout(Duration.ofSeconds(20))
					.POST(HttpRequest.BodyPublishers.ofString(form)).build();
			// No cookies, tokens or account login. A private list stays private.
			var response = WaveHttp.send(request, HttpResponse.BodyHandlers.ofByteArray());
			if (response.statusCode() != 200) throw new UnavailableException();
			Charset charset = StandardCharsets.UTF_8;
			var encoding = Pattern.compile("charset=([\\w-]+)", Pattern.CASE_INSENSITIVE)
					.matcher(response.headers().firstValue("Content-Type").orElse(""));
			if (encoding.find()) charset = Charset.forName(encoding.group(1));
			JsonObject page = playlist(new String(response.body(), charset));
			if (!target.owner().equals(string(page, "ownerId"))
					|| !target.playlist().equals(string(page, "id"))) throw new UnavailableException();
			Release release = parsePage(page);
			title = release.title();
			total = Math.max(total, release.total());
			for (Track track : release.tracks()) {
				if (tracks.size() >= MAX_TRACKS) break;
				tracks.add(track);
			}
			if (number(page, "hasMore") == 0 || tracks.size() >= MAX_TRACKS) break;
			int next = number(page, "nextOffset");
			if (next <= offset || release.tracks().isEmpty()) throw new UnavailableException();
			offset = next;
		}
		if (tracks.isEmpty()) throw new UnavailableException();
		return new Release(title, List.copyOf(tracks), Math.max(total, tracks.size()));
	}

	/** Parses a captured VK response without network or account state. */
	public static Release parse(String body) throws IOException {
		return parsePage(playlist(body));
	}

	private static JsonObject playlist(String body) throws IOException {
		try {
			JsonArray payload = JsonParser.parseString(body).getAsJsonObject().getAsJsonArray("payload");
			if (payload.get(0).getAsInt() != 0) throw new UnavailableException();
			JsonObject page = payload.get(1).getAsJsonArray().get(0).getAsJsonObject();
			if (!page.has("list") || !page.get("list").isJsonArray()) throw new UnavailableException();
			return page;
		} catch (RuntimeException e) { throw new UnavailableException(); }
	}

	private static Release parsePage(JsonObject page) throws IOException {
		List<Track> tracks = new ArrayList<>();
		try {
			for (JsonElement element : page.getAsJsonArray("list")) {
				if (!element.isJsonArray()) continue;
				JsonArray row = element.getAsJsonArray();
				if (row.size() < 6 || !row.get(3).isJsonPrimitive() || !row.get(4).isJsonPrimitive()) continue;
				String title = unescape(row.get(3).getAsString()).strip();
				String artist = unescape(row.get(4).getAsString()).strip();
				if (title.isEmpty()) continue;
				double seconds = row.get(5).isJsonPrimitive() ? row.get(5).getAsDouble() : 0;
				// A VK ID must never enter the YouTube cache or jam protocol.
				tracks.add(new Track("", title, artist, null, Math.max(0, seconds)));
			}
			return new Release(unescape(string(page, "title")), List.copyOf(tracks),
					Math.max(number(page, "totalCount"), tracks.size()));
		} catch (RuntimeException e) { throw new UnavailableException(); }
	}

	private static URI uri(String text) {
		try {
			URI uri = URI.create(text == null ? "" : text.trim());
			return "https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()) ? uri : null;
		} catch (IllegalArgumentException e) { return null; }
	}
	private static String string(JsonObject object, String key) {
		return object.has(key) && object.get(key).isJsonPrimitive() ? object.get(key).getAsString() : "";
	}
	private static int number(JsonObject object, String key) {
		return object.has(key) && object.get(key).isJsonPrimitive() ? object.get(key).getAsInt() : 0;
	}
	private static String unescape(String text) {
		var matcher = Pattern.compile("&#(x[0-9a-fA-F]+|[0-9]+);").matcher(text);
		StringBuilder result = new StringBuilder();
		while (matcher.find()) {
			String value = matcher.group(1);
			int code = Integer.parseInt(value.startsWith("x") ? value.substring(1) : value,
					value.startsWith("x") ? 16 : 10);
			matcher.appendReplacement(result, java.util.regex.Matcher.quoteReplacement(
					Character.isValidCodePoint(code) ? new String(Character.toChars(code)) : ""));
		}
		matcher.appendTail(result);
		return result.toString().replace("&quot;", "\"").replace("&#39;", "'")
				.replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">")
				.replace("&nbsp;", " ").replace("&amp;", "&");
	}
}
