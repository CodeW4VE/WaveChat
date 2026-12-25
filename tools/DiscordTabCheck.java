import xyz.w4ve.wavemotes.client.EmoteCatalog;

/**
 * The Discord tab of the picker: that it carries the emojis and that the filter
 * searches inside them.
 */
public final class DiscordTabCheck {
	public static void main(String[] args) {
		EmoteCatalog.load();
		int all = EmoteCatalog.discordAll("").size();
		int joy = EmoteCatalog.discordAll("joy").size();
		int nope = EmoteCatalog.discordAll("zzzzzznoexiste").size();
		System.out.println("emojis de Discord: " + all);
		System.out.println("con 'joy': " + joy);
		System.out.println("con basura: " + nope);
		boolean ok = all > 500 && joy > 0 && nope == 0;

		// Every emoji offered must have a picture in the jar. Minecraft's font has
		// no emoji of its own (its unifont data carries none), so one without art is
		// drawn as an empty square: 503 of the 1913 in the catalogue were showing up
		// like that in the Discord tab.
		java.util.List<xyz.w4ve.wavemotes.client.EmoteCatalog.Entry> offered =
				xyz.w4ve.wavemotes.client.EmoteCatalog.discordAll("");
		long noArt = offered.stream()
				.filter(e -> !xyz.w4ve.wavemotes.client.EmojiArt.covers(e.insert()))
				.count();
		System.out.println("  arte para " + xyz.w4ve.wavemotes.client.EmojiArt.size()
				+ " codepoints | se ofrecen " + offered.size());
		if (noArt != 0) {
			throw new AssertionError(noArt + " emojis ofrecidos SIN dibujo");
		}
		if (offered.size() < 1000) {
			throw new AssertionError("solo " + offered.size() + " emojis; el filtro se paso");
		}
		System.out.println("  OK    ninguno de los ofrecidos se queda sin dibujo");

		System.out.println(ok ? "OK" : "FALLA");
		System.exit(ok ? 0 : 1);
	}
}
