package xyz.w4ve.wavemotes.client.music;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.WaveMotesConfig;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Getting a song on <b>this</b> machine, instead of on the server.
 *
 * <p>The reason is not a preference, it is a wall: YouTube answers "confirm you
 * are not a bot" to any request coming from a datacenter address, so the server
 * cannot fetch anything. From a home connection the same request just works, no
 * account and no cookies, which is why whoever puts a song on is the one who
 * fetches it. Once it is fetched it lives on the server, so everybody else
 * listens to it even after that person leaves.
 *
 * <p>This runs {@code yt-dlp} and {@code ffmpeg} if they are installed. Nothing
 * is downloaded or installed on anyone's behalf: without them you can still
 * listen to anything somebody else already added.
 */
public final class LocalFetch {
	private LocalFetch() {}

	private static final long SEARCH_TIMEOUT_SECONDS = 90;
	private static final long FETCH_TIMEOUT_SECONDS = 600;

	/** Where yt-dlp usually lives, beyond whatever PATH says. */
	private static final String[] YTDLP_GUESSES = {
			"yt-dlp",
			System.getProperty("user.home") + "/.local/bin/yt-dlp",
			"/usr/local/bin/yt-dlp",
			"/usr/bin/yt-dlp",
			"/opt/homebrew/bin/yt-dlp",
			System.getProperty("user.home") + "/.local/bin/yt-dlp.exe",
	};
	/**
	 * Absolute paths FIRST, and the bare name only as a last resort.
	 *
	 * <p>{@code --ffmpeg-location} wants a real path: handing it "ffmpeg" makes
	 * yt-dlp answer "ffprobe and ffmpeg not found" even though running "ffmpeg"
	 * works fine here, because we resolve it through PATH and it does not.
	 */
	private static final String[] FFMPEG_GUESSES = {
			"/usr/bin/ffmpeg", "/usr/local/bin/ffmpeg", "/opt/homebrew/bin/ffmpeg",
			System.getProperty("user.home") + "/.local/bin/ffmpeg",
			"ffmpeg",
	};

	private static volatile String ytdlp;
	private static volatile String ffmpeg;
	/**
	 * The same tool, for us to run rather than to hand over.
	 *
	 * <p>Two fields because the two uses have different rules: yt-dlp needs an
	 * absolute path or it says it cannot find ffmpeg, while we start it through
	 * ProcessBuilder, which resolves PATH perfectly well. Keeping only the strict
	 * one would mean refusing to convert on a machine that can convert.
	 */
	private static volatile String ffmpegAny;
	private static volatile boolean looked;

	/** True if this machine can bring in a song nobody has added yet. */
	public static boolean available() {
		find();
		return ytdlp != null;
	}

	/** Path to yt-dlp, or null. Public so the settings screen can show it. */
	public static String ytdlpPath() {
		find();
		return ytdlp;
	}

	/** Forgets what was found, after the setting is changed by hand. */
	public static synchronized void forget() {
		looked = false;
		ytdlp = null;
		ffmpeg = null;
		ffmpegAny = null;
	}

	private static synchronized void find() {
		if (looked) {
			return;
		}
		looked = true;
		String configured = configuredPath();
		Path ours = ourCopy();
		if (configured != null && !configured.isBlank() && works(configured, "--version")) {
			ytdlp = configured;
		} else if (ours != null && Files.isRegularFile(ours) && works(ours.toString(), "--version")) {
			// The one we fetched ourselves comes first: if it is there, somebody said
			// yes to it on purpose.
			ytdlp = ours.toString();
		} else {
			for (String candidate : YTDLP_GUESSES) {
				if (works(candidate, "--version")) {
					ytdlp = candidate;
					break;
				}
			}
		}
		java.util.List<String> ffmpegs = new java.util.ArrayList<>();
		try {
			// The one fetched from the music screen comes first, like yt-dlp's.
			ffmpegs.add(ToolInstaller.ffmpegTarget().toString());
		} catch (Throwable ignored) {
			// No game around: no tools folder.
		}
		ffmpegs.addAll(java.util.List.of(FFMPEG_GUESSES));
		for (String candidate : ffmpegs) {
			if (!works(candidate, "-version")) {
				continue;
			}
			// Only an absolute path is worth passing on, and only if ffprobe is next
			// to it: yt-dlp needs both, and it looks for them in the same folder.
			if (ffmpegAny == null) {
				ffmpegAny = candidate;
			}
			if (Path.of(candidate).isAbsolute() && Files.isRegularFile(Path.of(candidate))) {
				ffmpeg = candidate;
				break;
			}
			if (ffmpeg == null) {
				ffmpeg = candidate;
			}
		}
		if (ffmpeg != null && !Path.of(ffmpeg).isAbsolute()) {
			// Found through PATH: no use to yt-dlp as it is, so it is dropped and
			// yt-dlp is left to find it on its own.
			ffmpeg = null;
		}
		WaveMotes.LOGGER.info("[WaveChat] yt-dlp: {} | ffmpeg: {}",
				ytdlp == null ? "not found" : ytdlp, ffmpeg == null ? "not found" : ffmpeg);
	}

	/** Where our own copy would be, or null outside the game. */
	private static Path ourCopy() {
		try {
			return ToolInstaller.ytdlpTarget();
		} catch (Throwable ignored) {
			// No game around: there is no config folder to look in.
			return null;
		}
	}

	/** The configured path, or empty outside the game (harnesses have no config). */
	private static String configuredPath() {
		try {
			return WaveMotesConfig.get().ytdlpPath;
		} catch (Throwable ignored) {
			return "";
		}
	}

	private static boolean works(String command, String flag) {
		try {
			Process process = new ProcessBuilder(command, flag)
					.redirectErrorStream(true).start();
			boolean done = process.waitFor(10, TimeUnit.SECONDS);
			if (!done) {
				process.destroyForcibly();
				return false;
			}
			return process.exitValue() == 0;
		} catch (Exception ignored) {
			// Not there, or not runnable. Either way it is not the one.
			return false;
		}
	}

	/** What the person typed, as yt-dlp wants it: a link stays, a name is searched. */
	private static String asQuery(String text) {
		return asQuery(text, 1);
	}

	private static String asQuery(String text, int results) {
		String clean = text.trim();
		return clean.matches("scsearch[0-9]{1,3}:.*") || clean.startsWith("http://") || clean.startsWith("https://")
				? clean : "ytsearch" + Math.max(1, results) + ":" + clean;
	}

	/**
	 * Several results to choose from, the way a music bot offers them.
	 *
	 * <p>Picking the first hit is right often enough to be annoying when it is
	 * not: covers, live versions and hour-long compilations all answer to the
	 * same words. A link still returns exactly one thing.
	 */
	public static List<Track> searchMany(String text, int limit)
			throws IOException, InterruptedException {
		find();
		if (ytdlp == null) {
			throw new IOException("yt-dlp is not installed on this computer");
		}
		// --flat-playlist keeps it fast: the details of five videos are not needed
		// to show a list, only the title, the length and the id.
		String output = run(SEARCH_TIMEOUT_SECONDS, ytdlp, "--no-playlist", "--skip-download",
				"--flat-playlist", "--dump-single-json", asQuery(text, limit));
		JsonObject info = JsonParser.parseString(output).getAsJsonObject();
		List<Track> results = new ArrayList<>();
		if (info.has("entries")) {
			for (var element : info.getAsJsonArray("entries")) {
				Track track = toTrack(element.getAsJsonObject());
				if (track != null) {
					results.add(track);
				}
				if (results.size() >= limit) {
					break;
				}
			}
		} else {
			Track single = toTrack(info);
			if (single != null) {
				results.add(single);
			}
		}
		return results;
	}

	/**
	 * True if this link is a whole record rather than one song.
	 *
	 * <p>Checked on the link and not on the answer so the difference can be told
	 * before spending a search: an album is offered as an album from the start.
	 */
	public static boolean isAlbum(String text) {
		String clean = text.trim().toLowerCase(java.util.Locale.ROOT);
		if (!clean.startsWith("http")) {
			return false;
		}
		return clean.contains("list=") || clean.contains("/playlist")
				|| clean.contains("/album/") || clean.contains("/sets/");
	}

	/**
	 * Every song of a record, in its order.
	 *
	 * <p>Note the absent {@code --no-playlist}: that flag is what makes every other
	 * call here take a single song out of whatever it is given, and it is exactly
	 * what has to go away to bring a whole album in.
	 */
	public static List<Track> album(String url, int limit)
			throws IOException, InterruptedException {
		find();
		if (ytdlp == null) {
			throw new IOException("yt-dlp is not installed on this computer");
		}
		String output = run(SEARCH_TIMEOUT_SECONDS, ytdlp, "--yes-playlist", "--flat-playlist",
				"--playlist-end", String.valueOf(limit), "--dump-single-json", url.trim());
		JsonObject info = JsonParser.parseString(output).getAsJsonObject();
		List<Track> tracks = new ArrayList<>();
		if (!info.has("entries")) {
			Track single = toTrack(info);
			if (single != null) {
				tracks.add(single);
			}
			return tracks;
		}
		for (var element : info.getAsJsonArray("entries")) {
			if (!element.isJsonObject()) {
				continue;
			}
			Track track = toTrack(element.getAsJsonObject());
			if (track != null) {
				tracks.add(track);
			}
			if (tracks.size() >= limit) {
				break;
			}
		}
		return tracks;
	}

	/** Name of a record, to say what was added. Empty if it has none. */
	public static String albumTitle(String url) {
		try {
			String output = run(SEARCH_TIMEOUT_SECONDS, ytdlp, "--yes-playlist",
					"--flat-playlist", "--playlist-end", "1", "--dump-single-json", url.trim());
			return string(JsonParser.parseString(output).getAsJsonObject(), "title");
		} catch (Exception ignored) {
			return "";
		}
	}

	private static Track toTrack(JsonObject info) {
		String id = string(info, "id");
		if (id.isEmpty()) {
			return null;
		}
		double seconds = info.has("duration") && !info.get("duration").isJsonNull()
				? info.get("duration").getAsDouble() : 0.0;
		String title = string(info, "track");
		if (title.isEmpty()) {
			title = string(info, "title");
		}
		String artist = string(info, "artist");
		if (artist.isEmpty()) {
			artist = string(info, "uploader");
		}
		if (artist.isEmpty()) {
			artist = string(info, "channel");
		}
		return new Track(id, title.isEmpty() ? id : title, artist, null, seconds);
	}

	/** Looks a song up without downloading it. Returns null if nothing matched. */
	public static Track search(String text) throws IOException, InterruptedException {
		find();
		if (ytdlp == null) {
			throw new IOException("yt-dlp is not installed on this computer");
		}
		String output = run(SEARCH_TIMEOUT_SECONDS, ytdlp, "--no-playlist", "--skip-download",
				"--dump-single-json", asQuery(text));
		JsonObject info = JsonParser.parseString(output).getAsJsonObject();
		// A search comes back as a playlist of results; the first one is the answer.
		if (info.has("entries")) {
			JsonArray entries = info.getAsJsonArray("entries");
			if (entries.isEmpty()) {
				return null;
			}
			info = entries.get(0).getAsJsonObject();
		}
		String id = string(info, "id");
		if (id.isEmpty()) {
			return null;
		}
		double seconds = info.has("duration") && !info.get("duration").isJsonNull()
				? info.get("duration").getAsDouble() : 0.0;
		String title = string(info, "track");
		if (title.isEmpty()) {
			title = string(info, "title");
		}
		String artist = string(info, "artist");
		if (artist.isEmpty()) {
			artist = string(info, "uploader");
		}
		return new Track(id, title.isEmpty() ? id : title, artist, null, seconds);
	}

	/**
	 * Downloads and converts to the OGG Vorbis that Minecraft understands.
	 *
	 * @return the audio file; a cover with the same name sits next to it if there was one
	 */
	public static Path fetch(String text, String id, Path dir)
			throws IOException, InterruptedException {
		find();
		if (ytdlp == null) {
			throw new IOException("yt-dlp is not installed on this computer");
		}
		Files.createDirectories(dir);
		// NOTHING is converted here, and that is the whole point: converting needs
		// ffmpeg, which on Windows is another 73 to 162 MB on top of yt-dlp, and
		// everybody plays on Windows. The audio is downloaded as it comes and the
		// server, which already has ffmpeg, turns it into what Minecraft can play.
		String target = dir.resolve(id).toString() + ".%(ext)s";
		String query = asQuery(text);
		String[] plain = {ytdlp, "--no-playlist", "-f", "bestaudio/best",
				"--write-thumbnail", "-o", target, query};
		try {
			runOnce(FETCH_TIMEOUT_SECONDS, plain);
		} catch (TurnedAway refused) {
			secondWay(refused, plain, target, query);
		}
		Path audio = newestWithPrefix(dir, id, AUDIO_EXTENSIONS);
		if (audio == null) {
			throw new IOException("nothing was downloaded");
		}
		return audio;
	}

	/**
	 * The same song over HLS, for when YouTube refuses the plain file.
	 *
	 * <p><b>Measured</b> (24-dic, a home connection, yt-dlp 2026.12.12, whole
	 * downloads): the plain file answered 403 in 9 of 33 tries, a different one
	 * each time, and the HLS copy of the same songs came down 18 times out of 18,
	 * five of them right after a 403. So this goes first: it takes seconds, while
	 * a new yt-dlp is 40 MB and asking another player needs one who agreed.
	 *
	 * <p>It is the second way and not the first because it is AAC at ~130 kbps
	 * where the plain file is Opus at ~142.
	 */
	private static void secondWay(TurnedAway refused, String[] plain, String target, String query)
			throws IOException, InterruptedException {
		if (refused.audioOnly) {
			WaveMotes.LOGGER.info("[WaveChat] YouTube refused the audio file; trying its HLS copy");
			try {
				// Without the flag a piece that fails is skipped in silence, and what
				// is left is a song with a hole in it.
				runOnce(FETCH_TIMEOUT_SECONDS, ytdlp, "--no-playlist", "-f",
						"bestaudio[protocol^=m3u8]/best[protocol^=m3u8]",
						"--abort-on-unavailable-fragments",
						"--write-thumbnail", "-o", target, query);
				return;
			} catch (IOException alsoNo) {
				// Refused as well, or a song without an HLS copy. What the person is
				// told is the first refusal: that is what sends it to another player.
				WaveMotes.LOGGER.info("[WaveChat] the HLS copy did not work either: {}",
						alsoNo.getMessage());
			}
		}
		if (!refreshTool()) {
			throw refused;
		}
		runOnce(FETCH_TIMEOUT_SECONDS, swapTool(plain));
	}

	/**
	 * Fetches a fresh yt-dlp when the old one is being turned away.
	 *
	 * <p>"Confirm you are not a bot" is often not about the connection at all: it
	 * is YouTube changing something and the copy on disk being from before the
	 * fix. yt-dlp ships those fixes constantly, so a copy that was installed
	 * weeks ago is the most likely reason a fetch stopped working.
	 *
	 * <p>Only our own copy is touched, only once an hour, and only after an
	 * actual failure. Somebody who pointed the setting at their own yt-dlp keeps
	 * whatever they chose: it is not ours to update.
	 */
	public static synchronized boolean refreshTool() {
		if (System.currentTimeMillis() - refreshedAt < REFRESH_EVERY) {
			return false;
		}
		refreshedAt = System.currentTimeMillis();
		try {
			Path ours = ToolInstaller.ytdlpTarget();
			if (ours == null || ytdlp == null || !ytdlp.equals(ours.toString())) {
				return false;
			}
			WaveMotes.LOGGER.info("[WaveChat] YouTube turned us away; fetching a newer "
					+ "yt-dlp in case that is why");
			ToolInstaller.install(message -> { });
			forget();
			find();
			return ytdlp != null;
		} catch (Throwable e) {
			// Throwable: outside the game (a harness) there is no tools folder at all.
			WaveMotes.LOGGER.debug("[WaveChat] could not refresh yt-dlp: {}", e.toString());
			return false;
		}
	}

	private static volatile long refreshedAt;
	private static final long REFRESH_EVERY = 3600_000L;

	/** True if this machine can convert audio by itself. */
	public static boolean canConvert() {
		find();
		return ffmpegAny != null;
	}

	/**
	 * Turns what was downloaded into the OGG Vorbis the game can play, here.
	 *
	 * <p>The server converts too, and it has to: ffmpeg on Windows is another
	 * 73-162 MB and most people will not have it. But when a machine <b>does</b>
	 * have it, sending three megabytes up and pulling six back down to get a file
	 * we are already holding is about five seconds of waiting for nothing.
	 *
	 * <p>Quality matches the server on purpose (q6, ~171 kbps): the same song
	 * should not sound different depending on who put it on.
	 */
	public static Path convert(Path source, Path target) throws IOException, InterruptedException {
		find();
		if (ffmpegAny == null) {
			throw new IOException("no ffmpeg here");
		}
		Files.createDirectories(target.getParent());
		Path temp = target.resolveSibling(target.getFileName() + ".converting");
		run(FETCH_TIMEOUT_SECONDS, ffmpegAny, "-hide_banner", "-loglevel", "error", "-y",
				"-i", source.toString(), "-vn", "-c:a", "libvorbis", "-q:a", "6",
				"-f", "ogg", temp.toString());
		if (!Files.isRegularFile(temp) || Files.size(temp) == 0) {
			Files.deleteIfExists(temp);
			throw new IOException("ffmpeg left nothing");
		}
		Files.move(temp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		return target;
	}

	/**
	 * Converts straight into a stream, so it can be played while it converts.
	 *
	 * <p><b>Measured</b>: downloading a song takes about three seconds and
	 * encoding it to Vorbis another four, and waiting for both is most of the
	 * wait. The encode has to happen (Minecraft decodes nothing else), but
	 * nothing says it has to finish first: Ogg is written page by page, so the
	 * first second of music exists long before the last one does.
	 *
	 * <p>Handing back the process's own output means the caller can treat it
	 * exactly like a download — the same code that plays a song arriving over the
	 * network plays one arriving out of ffmpeg.
	 */
	public static Process convertStreaming(Path source) throws IOException {
		find();
		if (ffmpegAny == null) {
			throw new IOException("no ffmpeg here");
		}
		return new ProcessBuilder(ffmpegAny, "-hide_banner", "-loglevel", "error",
				"-i", source.toString(), "-vn", "-c:a", "libvorbis", "-q:a", "6",
				"-f", "ogg", "pipe:1")
				.redirectError(ProcessBuilder.Redirect.DISCARD)
				.start();
	}

	/** The picture that came with a track, whatever format it arrived in. */
	public static Path artOf(Path audio, String id) {
		return newestWithPrefix(audio.getParent(), id, ART_EXTENSIONS);
	}

	/** Audio yt-dlp may leave behind, since nothing is converted any more. */
	private static final String[] AUDIO_EXTENSIONS =
			{".webm", ".m4a", ".opus", ".mp3", ".ogg", ".mp4", ".aac", ".wav"};
	private static final String[] ART_EXTENSIONS = {".webp", ".jpg", ".jpeg", ".png"};

	private static Path newestWithPrefix(Path dir, String id, String[] extensions) {
		for (String extension : extensions) {
			Path candidate = dir.resolve(id + extension);
			if (Files.isRegularFile(candidate)) {
				return candidate;
			}
		}
		return null;
	}

	/** YouTube refused this computer; the message is already the one to show. */
	private static final class TurnedAway extends IOException {
		private static final long serialVersionUID = 1L;
		/** It answered about the song and refused only the audio: another copy may work. */
		final boolean audioOnly;

		TurnedAway(String message, boolean audioOnly) {
			super(message);
			this.audioOnly = audioOnly;
		}
	}

	/** Runs a tool, with one retry on a fresh yt-dlp if YouTube turned it away. */
	private static String run(long timeoutSeconds, String... command)
			throws IOException, InterruptedException {
		try {
			return runOnce(timeoutSeconds, command);
		} catch (TurnedAway refused) {
			// This is the failure that a newer yt-dlp usually fixes, and the person
			// on the other side has no way of knowing that.
			if (!refreshTool()) {
				throw refused;
			}
			return runOnce(timeoutSeconds, swapTool(command));
		}
	}

	private static String runOnce(long timeoutSeconds, String... command)
			throws IOException, InterruptedException {
		Process process = new ProcessBuilder(command).redirectErrorStream(false).start();
		String output;
		String error;
		try (InputStream out = process.getInputStream();
				InputStream err = process.getErrorStream()) {
			output = new String(out.readAllBytes(), StandardCharsets.UTF_8);
			error = new String(err.readAllBytes(), StandardCharsets.UTF_8);
		}
		if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
			process.destroyForcibly();
			throw new IOException("it took too long");
		}
		if (process.exitValue() != 0) {
			String complaint = error.isBlank() ? output : error;
			String lower = complaint.toLowerCase(java.util.Locale.ROOT);
			if (turnedAway(lower)) {
				throw new TurnedAway(friendly(complaint),
						lower.contains("unable to download video data"));
			}
			throw new IOException(friendly(complaint));
		}
		return output;
	}

	/**
	 * A tool's complaint, in words that mean something to whoever reads them.
	 *
	 * <p>yt-dlp's own wording ends up in the middle of the game's chat, and
	 * "Sign in to confirm you're not a bot. Use --cookies-from-browser" followed
	 * by a link to a wiki is not something to hand somebody who wanted to hear a
	 * song. The cases worth naming are named; the rest keep the last line, which
	 * is usually the real reason.
	 */
	private static String friendly(String text) {
		String lower = text.toLowerCase(java.util.Locale.ROOT);
		if (turnedAway(lower)) {
			// Nothing the person can do, and nothing broken: YouTube simply does
			// not like their address today. Somebody else adding the song fixes it
			// for everyone, which is what the server is for.
			return "YouTube is not answering this computer right now; "
					+ "ask whoever is playing it to add it";
		}
		if (lower.contains("video unavailable") || lower.contains("private video")) {
			return "that video is not available";
		}
		if (lower.contains("no video results") || lower.contains("no results")) {
			return "I could not find that one";
		}
		if (lower.contains("ffmpeg") || lower.contains("ffprobe")) {
			return "the audio tool is missing on this computer";
		}
		return tail(text);
	}

	/**
	 * YouTube refusing this computer, in any of its wordings.
	 *
	 * <p>"Confirm you're not a bot" is the polite one. The other is a bare
	 * {@code HTTP Error 403: Forbidden} on the audio itself, after the search and
	 * the details went through (hai_dan, 16-dic, PLAY-6985: playing from China
	 * through a proxy). Both mean the same for the person: this machine will not
	 * get the file today, a newer yt-dlp may, and anybody else on the server
	 * almost certainly can. Before this, the 403 skipped both and ended the song.
	 */
	static boolean turnedAway(String lower) {
		return lower.contains("not a bot") || lower.contains("sign in to confirm")
				|| lower.contains("http error 403") || lower.contains("403: forbidden")
				|| lower.contains("unable to download video data");
	}

	/** The same command, run with whatever yt-dlp is now on disk. */
	private static String[] swapTool(String[] command) {
		String[] again = command.clone();
		if (again.length > 0 && ytdlp != null) {
			again[0] = ytdlp;
		}
		return again;
	}

	/** The last useful line of a tool's complaint, without the wall of warnings. */
	private static String tail(String text) {
		String[] lines = text.strip().split("\n");
		for (int i = lines.length - 1; i >= 0; i--) {
			String line = lines[i].strip();
			if (!line.isEmpty() && !line.startsWith("WARNING")) {
				return line.length() > 180 ? line.substring(0, 177) + "..." : line;
			}
		}
		return "it failed without saying why";
	}

	private static String string(JsonObject object, String key) {
		return object.has(key) && !object.get(key).isJsonNull()
				? object.get(key).getAsString() : "";
	}
}
