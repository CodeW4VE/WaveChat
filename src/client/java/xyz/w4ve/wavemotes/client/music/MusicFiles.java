package xyz.w4ve.wavemotes.client.music;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Finding audio on this machine, for trying things out without a server.
 *
 * <p>The whole reason this exists: {@code ~} is a <b>shell</b> thing. The shell
 * turns it into the home directory before a program ever sees it, so pasting a
 * path that works in a terminal into a Minecraft command hands Java a folder
 * literally named "~", and it answers, correctly and uselessly, that there is no
 * such file.
 */
public final class MusicFiles {
	private MusicFiles() {}

	/** Where tracks are looked for by name, in order. */
	private static final String[] MUSIC_DIRS = {"Música", "Musica", "Music"};

	/**
	 * Turns what somebody typed into a real file, or null.
	 *
	 * <p>Accepts an absolute path, one starting with {@code ~}, one relative to
	 * the home directory, and a bare name, which is looked for in the usual music
	 * folders. Quotes are dropped: copying a path from a file manager brings them
	 * along.
	 */
	public static Path resolve(String typed) {
		if (typed == null) {
			return null;
		}
		String clean = typed.trim().replace("\"", "").replace("'", "");
		if (clean.isEmpty()) {
			return null;
		}
		Path home = home();
		List<Path> candidates = new ArrayList<>();
		if (clean.equals("~")) {
			return null;
		}
		if (clean.startsWith("~/") || clean.startsWith("~\\")) {
			candidates.add(home.resolve(clean.substring(2)));
		} else {
			candidates.add(Path.of(clean));
			if (!Path.of(clean).isAbsolute()) {
				candidates.add(home.resolve(clean));
				for (String dir : MUSIC_DIRS) {
					candidates.add(home.resolve(dir).resolve(clean));
				}
			}
		}
		for (Path candidate : candidates) {
			if (Files.isRegularFile(candidate)) {
				return candidate;
			}
		}
		return null;
	}

	/** The cover sitting next to a track, or null. */
	public static String artNextTo(Path track) {
		String name = track.getFileName().toString().replaceFirst("\\.[^.]+$", "");
		for (String extension : new String[] {".png", ".jpg", ".jpeg", ".webp"}) {
			Path candidate = track.resolveSibling(name + extension);
			if (Files.isRegularFile(candidate)) {
				return candidate.toString();
			}
		}
		return null;
	}

	/** Builds the track for a file, reading its length so the bar has a scale. */
	public static Track trackOf(Path file) {
		String name = file.getFileName().toString().replaceFirst("\\.[^.]+$", "");
		return new Track(file.toString(), name, "", artNextTo(file), OggDuration.of(file));
	}

	/** Every ogg under the music folders, for the list in the screen. */
	public static List<Path> library() {
		List<Path> found = new ArrayList<>();
		Path home = home();
		for (String dir : MUSIC_DIRS) {
			Path root = home.resolve(dir);
			if (!Files.isDirectory(root)) {
				continue;
			}
			// Two levels is enough for "Music/Album/track.ogg" and keeps a huge
			// library from freezing the screen while it is walked.
			try (Stream<Path> walk = Files.walk(root, 2)) {
				walk.filter(Files::isRegularFile)
						.filter(p -> p.getFileName().toString().toLowerCase().endsWith(".ogg"))
						.forEach(found::add);
			} catch (IOException ignored) {
				// A folder we cannot read is not worth a message: it just has no tracks.
			}
		}
		found.sort(Comparator.comparing(p -> p.getFileName().toString().toLowerCase()));
		return found;
	}

	private static Path home() {
		return Path.of(System.getProperty("user.home", "."));
	}
}
