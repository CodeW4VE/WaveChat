package xyz.w4ve.wavemotes.client.music;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.WaveHttp;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Records, from a database that knows what a record is.
 *
 * <p>Searching YouTube for "in rainbows" answers with playlists, and a playlist
 * was made by a person, so what shows under the title is <b>whoever built the
 * list</b>: ExoArchive, Mica Medusa, Matthew LeFebvre. Correct, and useless.
 * Nobody looking for In Rainbows is looking for Mica Medusa.
 *
 * <p>MusicBrainz answers "In Rainbows, Radiohead, 2007" and then hands over the
 * ten songs in their order with their real lengths. It is free, it is open, it
 * needs no account and no key, and being wrong about who made a record is the
 * one thing it cannot be.
 *
 * <p>The audio still comes from YouTube, the same as with a Spotify link: this
 * decides <b>what to look for</b>, which is exactly where the searching was
 * going wrong.
 *
 * <p><b>One request at a time and a name in the User-Agent</b>: that is what
 * they ask of anyone using it, and it is a free service run by volunteers.
 */
public final class MusicBrainz {
	private MusicBrainz() {}

	private static final String ROOT = "https://musicbrainz.org/ws/2/";
	/** They ask for something that says who is calling and how to reach them. */
	private static final String AGENT = "WaveChat/1.0 (https://w4ve.xyz)";
	private static final Duration TIMEOUT = Duration.ofSeconds(15);

	/** Their rule is one request a second. This keeps to it without thinking. */
	private static final Object LOCK = new Object();
	private static long lastCall;

	/**
	 * Records whose name matches, newest and most relevant first.
	 *
	 * @return albums whose id is the MusicBrainz release group
	 */
	public static List<YouTubeSearch.Album> albums(String query, int limit) throws Exception {
		String text = query == null ? "" : query.trim();
		if (text.isEmpty()) {
			return List.of();
		}
		JsonObject json = ask("release-group?query=" + encode("primarytype:album AND "+catalogQuery(text,"releasegroup"))
				+ "&fmt=json&limit=" + Math.max(1, limit * 2));
		List<YouTubeSearch.Album> found = new ArrayList<>();
		for (JsonElement element : array(json, "release-groups")) {
			if (!element.isJsonObject()) {
				continue;
			}
			JsonObject group = element.getAsJsonObject();
			String title = string(group, "title");
			String id = string(group, "id");
			if (title.isEmpty() || id.isEmpty()) {
				continue;
			}
			StringBuilder artist = new StringBuilder();
			for (JsonElement credit : array(group, "artist-credit")) {
				if (!credit.isJsonObject()) {
					continue;
				}
				JsonObject who = object(credit.getAsJsonObject(), "artist");
				if (who == null) {
					continue;
				}
				if (artist.length() > 0) {
					artist.append(", ");
				}
				artist.append(string(who, "name"));
			}
			String year = string(group, "first-release-date");
			if (year.length() >= 4) {
				year = year.substring(0, 4);
			}
			// The year rides along in the artist line: two records with the same
			// name by the same band is normal (an album and its remaster), and the
			// year is the only thing that tells them apart at a glance.
			String label = artist.toString();
			if (!year.isEmpty()) {
				label = label.isEmpty() ? year : label + "  ·  " + year;
			}
			// Songs are not known yet: asking for the track list of every result
			// would be one request per row, on a service run by volunteers.
			found.add(new YouTubeSearch.Album(id, title, label, 0));
			if (found.size() >= limit) {
				break;
			}
		}
		return found;
	}

	/**
	 * The songs of a record, in their order.
	 *
	 * <p>Asked for only when a record is opened, which is why the list shows no
	 * track count until then.
	 */
    private static String catalogQuery(String text,String field){
        if(text.contains(":"))return text;
        var parts=new ArrayList<String>();
        for(String token:text.split("\\s+")){
            if(token.isBlank())continue;
            String quoted="\""+token.replace("\\","\\\\").replace("\"","\\\"")+"\"";
            parts.add("("+field+":"+quoted+" OR artist:"+quoted+"^2)");if(parts.size()>=12)break;
        }
        return String.join(" AND ",parts);
    }

    public static List<Track> songs(String query,int limit)throws Exception {
        var json=ask("recording?query="+encode("("+catalogQuery(query.trim(),"recording")+") AND primarytype:album AND status:official AND NOT video:true")+"&fmt=json&limit="+Math.max(1,limit*2));
        var tracks=new ArrayList<Track>();var seen=new java.util.HashSet<String>();
        for(var element:array(json,"recordings")){
            var row=element.getAsJsonObject();String title=string(row,"title"),artist=creditedArtist(row);
            if(title.isBlank()||!seen.add((title+"\u0000"+artist).toLowerCase(java.util.Locale.ROOT)))continue;
            double seconds=row.has("length")&&!row.get("length").isJsonNull()?row.get("length").getAsDouble()/1000:0;
            tracks.add(new Track("",title,artist,null,seconds));if(tracks.size()>=limit)break;
        }
        return List.copyOf(tracks);
    }

	public static List<Track> tracks(String releaseGroupId, int limit) throws Exception {
		JsonObject json = ask("release?release-group=" + encode(releaseGroupId)
				+ "&fmt=json&limit=1&inc=recordings+artist-credits");
		JsonArray releases = array(json, "releases");
		if (releases.isEmpty()) {
			return List.of();
		}
		JsonObject release = releases.get(0).getAsJsonObject();
		String artist = creditedArtist(release);
		List<Track> tracks = new ArrayList<>();
		for (JsonElement medium : array(release, "media")) {
			if (!medium.isJsonObject()) {
				continue;
			}
			for (JsonElement element : array(medium.getAsJsonObject(), "tracks")) {
				if (!element.isJsonObject()) {
					continue;
				}
				JsonObject entry = element.getAsJsonObject();
				String title = string(entry, "title");
				if (title.isEmpty()) {
					continue;
				}
				double seconds = entry.has("length") && entry.get("length").isJsonPrimitive()
						? entry.get("length").getAsLong() / 1000.0 : 0;
				// No id, like a track read off a Spotify link: it is a name to go
				// and find when its turn comes.
				tracks.add(new Track("", title, artist, null, seconds));
				if (tracks.size() >= limit) {
					return tracks;
				}
			}
		}
		return tracks;
	}

	private static String creditedArtist(JsonObject release) {
		StringBuilder artist = new StringBuilder();
		for (JsonElement credit : array(release, "artist-credit")) {
			if (!credit.isJsonObject()) {
				continue;
			}
			JsonObject who = object(credit.getAsJsonObject(), "artist");
			if (who == null) {
				continue;
			}
			if (artist.length() > 0) {
				artist.append(", ");
			}
			artist.append(string(who, "name"));
		}
		return artist.toString();
	}

	/**
	 * One call, waiting its turn and trying again if it is turned away.
	 *
	 * <p>MusicBrainz answers <b>503</b> when it decides you are asking too fast,
	 * and it does so even at what looks like one request a second: the limit is
	 * counted at their end, over everyone sharing an address, and it is not
	 * something a client can predict. They say to back off and retry, so that is
	 * what this does. Treating a 503 as a failure would mean an album search that
	 * works four times out of five, which is worse than one that takes a second
	 * longer.
	 */
	private static JsonObject ask(String path) throws Exception {
		Exception last = null;
		for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
			synchronized (LOCK) {
				long wait = GAP_MILLIS - (System.currentTimeMillis() - lastCall);
				if (wait > 0) {
					Thread.sleep(wait);
				}
				lastCall = System.currentTimeMillis();
			}
			HttpRequest request = HttpRequest.newBuilder(URI.create(ROOT + path))
					.header("User-Agent", AGENT)
					.header("Accept", "application/json")
					.timeout(TIMEOUT)
					.GET().build();
			HttpResponse<String> response = WaveHttp.sendFollowing(
					request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
			if (response.statusCode() == 200) {
				return JsonParser.parseString(response.body()).getAsJsonObject();
			}
			if (response.statusCode() != 503) {
				throw new IllegalStateException("HTTP " + response.statusCode());
			}
			last = new IllegalStateException("HTTP 503");
			// Longer each time: if the first extra second was not enough, another
			// one right away will not be either.
			Thread.sleep(700L * (attempt + 1));
		}
		throw last;
	}

	/** Their limit is one a second; a little over it costs nothing and asks less. */
	private static final long GAP_MILLIS = 1100;
	private static final int ATTEMPTS = 4;

	/**
	 * Where the sleeve of a record lives.
	 *
	 * <p>The Cover Art Archive answers by release group, which is the same id the
	 * search already returned, so a cover costs nothing to work out: no extra
	 * lookup, just an address. 250 pixels is more than enough for something drawn
	 * at twenty.
	 *
	 * <p>Plenty of records have no cover there and it answers 404. That is fine
	 * and expected: the row simply has no picture, which is what it had before.
	 */
	public static String cover(String releaseGroupId) {
		if (!isReleaseGroup(releaseGroupId)) {
			return null;
		}
		return "https://coverartarchive.org/release-group/" + releaseGroupId + "/front-250";
	}

	/** True if this id came from here rather than from YouTube. */
	public static boolean isReleaseGroup(String id) {
		// A MusicBrainz id is a UUID; a YouTube playlist id is not.
		return id != null && id.length() == 36 && id.charAt(8) == '-';
	}

	private static JsonObject object(JsonObject parent, String key) {
		return parent != null && parent.has(key) && parent.get(key).isJsonObject()
				? parent.getAsJsonObject(key) : null;
	}

	private static JsonArray array(JsonObject parent, String key) {
		return parent != null && parent.has(key) && parent.get(key).isJsonArray()
				? parent.getAsJsonArray(key) : new JsonArray();
	}

	private static String string(JsonObject parent, String key) {
		return parent != null && parent.has(key) && parent.get(key).isJsonPrimitive()
				? parent.get(key).getAsString() : "";
	}

	private static String encode(String value) {
		return URLEncoder.encode(value, StandardCharsets.UTF_8);
	}

	static {
		WaveMotes.LOGGER.debug("[WaveChat] album search backed by MusicBrainz");
	}
}
