package xyz.w4ve.wavemotes.client.music;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * What plays next.
 *
 * <p>It exists because of albums: putting a record on means queueing a dozen
 * songs, not choosing one twelve times. It is also what a shared session will
 * hand around later, so the order lives in one place from the start.
 *
 * <p>Deliberately dumb and in memory only. A queue that survives restarts would
 * mean deciding what to do with a list of songs whose files may be long gone.
 */
public final class MusicQueue {
	private MusicQueue() {}

	private static final List<Track> UPCOMING = Collections.synchronizedList(new ArrayList<>());

	/**
	 * What has already been played, newest first.
	 *
	 * <p>Kept so there can be a "previous" at all: a queue only knows what is
	 * coming, and going back means remembering what went. Capped, because this
	 * is for stepping back a couple of songs, not a listening history.
	 */
	private static final List<Track> PLAYED = Collections.synchronizedList(new ArrayList<>());
	private static final int REMEMBER = 20;

	/** Called when a track starts, so it can be stepped back to later. */
	public static void remember(Track track) {
		if (track == null) {
			return;
		}
		synchronized (PLAYED) {
			// The same song twice in a row is one entry: pressing back should walk
			// away from it, not through it.
			if (!PLAYED.isEmpty() && PLAYED.get(0).id().equals(track.id())) {
				return;
			}
			PLAYED.add(0, track);
			while (PLAYED.size() > REMEMBER) {
				PLAYED.remove(PLAYED.size() - 1);
			}
		}
	}

	/** The one before this one, taken off the history. Null if there is none. */
	public static Track previous() {
		synchronized (PLAYED) {
			// The first entry is the song playing now, so the one before it is the
			// second.
			if (PLAYED.size() < 2) {
				return null;
			}
			PLAYED.remove(0);
			return PLAYED.remove(0);
		}
	}

	public static boolean hasPrevious() {
		return PLAYED.size() >= 2;
	}

	/** Puts a song back at the front, for when we step away from it. */
	public static void pushFront(Track track) {
		if (track != null) {
			UPCOMING.add(0, track);
		}
	}

	public static void add(Track track) {
		if (track != null) {
			UPCOMING.add(track);
		}
	}

	public static void addAll(List<Track> tracks) {
		for (Track track : tracks) {
			add(track);
		}
	}

	/** Resolve an album row in place, without moving it or re-adding a removed row. */
	public static void resolved(Track original, Track ready) {
		synchronized (UPCOMING) {
			for (int i = 0; i < UPCOMING.size(); i++) {
				if (UPCOMING.get(i) == original) UPCOMING.set(i, ready);
			}
		}
	}

	/** Takes the next one out, or null when there is nothing left. */
	public static Track poll() {
		synchronized (UPCOMING) {
			return UPCOMING.isEmpty() ? null : UPCOMING.remove(0);
		}
	}

	public static List<Track> upcoming() {
		synchronized (UPCOMING) {
			return List.copyOf(UPCOMING);
		}
	}

	public static int size() {
		return UPCOMING.size();
	}

	public static void clear() {
		UPCOMING.clear();
	}

	/** Where the queue waits between sessions. */
	private static java.nio.file.Path file() {
		return xyz.w4ve.wavemotes.client.WaveChatPaths.root().resolve("queue.json");
	}

	/** Called on shutdown. */
	public static void persist() {
		save(file());
	}

	/**
	 * Called at startup: the queue comes back, but nothing starts playing.
	 *
	 * <p>Music starting on its own because the game opened would be a mod making
	 * noise nobody asked for. What was on sits at the front of the queue with the
	 * second it had reached, so pressing play carries on from exactly there.
	 */
	public static void restore() {
		java.util.List<Track> back = load(file());
		if (back.isEmpty()) {
			return;
		}
		synchronized (UPCOMING) {
			UPCOMING.clear();
			UPCOMING.addAll(back);
		}
		resumeSeconds = resumeAt(file());
		xyz.w4ve.wavemotes.WaveMotes.LOGGER.info(
				"[WaveChat] the queue from last time is back: {} song(s)", back.size());
	}

	/** Seconds into the first song, from where the game was closed. */
	public static double resumeSeconds() {
		return resumeSeconds;
	}

	public static void clearResume() {
		resumeSeconds = 0;
	}

	private static volatile double resumeSeconds;

	/**
	 * Keeps the queue on disk, so closing the game does not throw it away.
	 *
	 * <p>The comment at the top of this class used to say a queue that survives a
	 * restart would mean deciding what to do with songs whose files may be gone.
	 * The answer turned out to be easy: a song that cannot be fetched is skipped
	 * already, so it is the same problem the queue solves every day. Losing an
	 * album because the game restarted is the worse of the two.
	 */
	public static void save(java.nio.file.Path file) {
		try {
			var out = new com.google.gson.JsonArray();
			Track now = MusicPlayer.track();
			if (now != null && MusicPlayer.isPlaying()) {
				// What was playing goes back at the front, with where it had got
				// to: coming back to the middle of a song is what you left.
				out.add(toJson(now, MusicPlayer.position()));
			}
			for (Track track : upcoming()) {
				out.add(toJson(track, 0));
			}
			java.nio.file.Files.createDirectories(file.getParent());
			var temporary=file.resolveSibling(file.getFileName()+".tmp");
            java.nio.file.Files.writeString(temporary,out.toString());
            try{java.nio.file.Files.move(temporary,file,java.nio.file.StandardCopyOption.REPLACE_EXISTING,java.nio.file.StandardCopyOption.ATOMIC_MOVE);}
            catch(java.nio.file.AtomicMoveNotSupportedException e){java.nio.file.Files.move(temporary,file,java.nio.file.StandardCopyOption.REPLACE_EXISTING);}
		} catch (Exception e) {
			// A queue that could not be written is not worth a crash on shutdown.
			xyz.w4ve.wavemotes.WaveMotes.LOGGER.debug(
					"[WaveChat] could not save the queue: {}", e.toString());
		}
	}

	/** What was queued last time, newest first. Empty if there was nothing. */
	public static List<Track> load(java.nio.file.Path file) {
		try {
			if (!java.nio.file.Files.isRegularFile(file)) {
				return List.of();
			}
			var array = com.google.gson.JsonParser.parseString(
					java.nio.file.Files.readString(file)).getAsJsonArray();
			List<Track> back = new ArrayList<>();
			for (var element : array) {
				var entry = element.getAsJsonObject();
				back.add(new Track(text(entry, "id"), text(entry, "title"),
						text(entry, "artist"),
						text(entry, "art").isEmpty() ? null : text(entry, "art"),
						entry.has("seconds") ? entry.get("seconds").getAsDouble() : 0));
			}
			return back;
		} catch (Exception e) {
			xyz.w4ve.wavemotes.WaveMotes.LOGGER.debug(
					"[WaveChat] could not read the queue: {}", e.toString());
			return List.of();
		}
	}

	/** Where the last song had got to, so it can carry on from there. */
	public static double resumeAt(java.nio.file.Path file) {
		try {
			var array = com.google.gson.JsonParser.parseString(
					java.nio.file.Files.readString(file)).getAsJsonArray();
			if (array.isEmpty()) {
				return 0;
			}
			var first = array.get(0).getAsJsonObject();
			double at=first.has("at")?first.get("at").getAsDouble():0;return Double.isFinite(at)?Math.max(0,at):0;
		} catch (Exception ignored) {
			return 0;
		}
	}

	private static com.google.gson.JsonObject toJson(Track track, double at) {
		var entry = new com.google.gson.JsonObject();
		entry.addProperty("id", track.id());
		entry.addProperty("title", track.title());
		entry.addProperty("artist", track.artist());
		entry.addProperty("art", track.artUrl() == null ? "" : track.artUrl());
		entry.addProperty("seconds", track.seconds());
		if (at > 0) {
			entry.addProperty("at", at);
		}
		return entry;
	}

	private static String text(com.google.gson.JsonObject entry, String key) {
		return entry.has(key) && entry.get(key).isJsonPrimitive()
				? entry.get(key).getAsString() : "";
	}

	/** Drops one by position, for the list in the screen. */
	public static void remove(int index) {
		synchronized (UPCOMING) {
			if (index >= 0 && index < UPCOMING.size()) {
				UPCOMING.remove(index);
			}
		}
	}

	/**
	 * Moves one song one place up or down.
	 *
	 * <p>A queue you cannot reorder is a queue you have to empty and rebuild
	 * whenever you change your mind about what comes next.
	 *
	 * @param delta -1 for up, 1 for down
	 * @return where it ended up, so the screen can follow it with the pointer
	 */
	public static int move(int index, int delta) {
		synchronized (UPCOMING) {
			int target = index + delta;
			if (index < 0 || index >= UPCOMING.size()
					|| target < 0 || target >= UPCOMING.size()) {
				// Already at the end it was heading for. Nothing moves, and the
				// answer is where it still is.
				return Math.max(0, Math.min(UPCOMING.size() - 1, index));
			}
			UPCOMING.add(target, UPCOMING.remove(index));
			return target;
		}
	}
}
