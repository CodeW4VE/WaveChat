package xyz.w4ve.wavemotes.client.music;

/**
 * What is playing, as the rest of the mod needs to see it.
 *
 * @param id      stable identifier, also what picks the vinyl: the same song
 *                always gets the same record instead of a random one each time
 * @param title   song name, already trimmed by whoever published it
 * @param artist  may be empty; the HUD simply leaves that line out
 * @param artUrl  cover to cut into a circle, or null for the bare vinyl
 * @param seconds length, 0 when unknown (no progress bar then)
 */
public record Track(String id, String title, String artist, String artUrl, double seconds) {
	public Track {
		id = id == null ? "" : id;
		title = title == null ? "" : title;
		artist = artist == null ? "" : artist;
	}

    public boolean local(){return id.indexOf('/')>=0||id.indexOf('\\')>=0||id.toLowerCase(java.util.Locale.ROOT).endsWith(".ogg");}

	public boolean hasArt() {
		return artUrl != null && !artUrl.isEmpty();
	}
}
