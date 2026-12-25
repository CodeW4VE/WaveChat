import xyz.w4ve.wavemotes.client.EmoteCatalog;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The same emote showing up twice in autocomplete.
 *
 * <p>The publisher keeps whatever capitalisation Discord had when the emote was
 * added, so the manifest can carry `liemeter` while the jar embeds `LieMeter`.
 * Merging by exact name added both and the popup drew the same face twice (six
 * of them in production: liemeter, realization, sadge, hooray, happydigger,
 * whiplash).
 *
 * <p>What matters here is not only that the duplicate disappears: writing
 * `:liemeter:` has to keep working, and an emote that really is new has to keep
 * entering the catalog.
 */
public class CatalogDedupeCheck {
	static int fails = 0;

	static void check(String what, Object got, Object expected) {
		boolean ok = String.valueOf(got).equals(String.valueOf(expected));
		if (!ok) fails++;
		System.out.println((ok ? "  OK    " : "  FALLA ") + what + ": " + got
				+ (ok ? "" : " (esperaba " + expected + ")"));
	}

	static long countIgnoringCase(List<String> names, String name) {
		return names.stream().filter(n -> n.equalsIgnoreCase(name)).count();
	}

	public static void main(String[] args) {
		EmoteCatalog.load();
		List<String> embedded = EmoteCatalog.builtinNames();
		int embeddedSize = embedded.size();
		System.out.println("catalogo embebido: " + embeddedSize + " emotes propios");

		// An embedded name to play with, whichever the jar happens to ship.
		String sample = embedded.stream().filter(n -> !n.equals(n.toLowerCase(Locale.ROOT)))
				.findFirst().orElse(embedded.get(0));
		String lower = sample.toLowerCase(Locale.ROOT);
		String glyph = EmoteCatalog.builtinInsert(sample);
		System.out.println("emote de muestra: " + sample + " -> U+"
				+ Integer.toHexString(glyph.codePointAt(0)).toUpperCase(Locale.ROOT));

		// The manifest publishes it lowercase, with ANOTHER codepoint, plus one
		// genuinely new emote. That is exactly what production looked like.
		Map<String, Integer> manifest = new LinkedHashMap<>();
		manifest.put(lower, 0xE0F0);
		manifest.put("BrandNewEmote", 0xE0F1);
		EmoteCatalog.mergeDynamic(manifest);

		List<String> after = EmoteCatalog.builtinNames();
		check("el duplicado por mayusculas no entra", countIgnoringCase(after, sample), 1L);
		check("el que si es nuevo entra", countIgnoringCase(after, "BrandNewEmote"), 1L);
		check("el catalogo crece solo con el nuevo", after.size(), embeddedSize + 1);
		check("gana el glifo embebido", EmoteCatalog.builtinInsert(sample), glyph);
		check("y el nombre publicado apunta al mismo",
				EmoteCatalog.builtinInsert(lower), glyph);

		// Writing it by hand keeps working in either capitalisation: the sign and
		// the book expand on confirm and there is nothing to fall back on.
		check("':" + sample + ":' se expande", EmoteCatalog.expandShortcodes(":" + sample + ":"), glyph);
		check("':" + lower + ":' tambien", EmoteCatalog.expandShortcodes(":" + lower + ":"), glyph);
		check("':" + sample.toUpperCase(Locale.ROOT) + ":' tambien",
				EmoteCatalog.expandShortcodes(":" + sample.toUpperCase(Locale.ROOT) + ":"), glyph);
		check("un nombre inventado se sigue dejando en paz",
				EmoteCatalog.expandShortcodes(":noexiste_jamas:"), ":noexiste_jamas:");

		// Merging twice must not add anything either (the sync runs on every join).
		EmoteCatalog.mergeDynamic(manifest);
		check("mergear dos veces no duplica", EmoteCatalog.builtinNames().size(), embeddedSize + 1);

		// A name we share with Discord is NOT a duplicate: `:EyEs:` is the MineWave
		// emote and `:eyes:` is the 👀. Six pairs collide today, `:monkey:` included,
		// so this is not a corner case: an exact name has to win.
		System.out.println();
		String shared = embedded.stream()
				.filter(n -> EmoteCatalog.discordHas(n.toLowerCase(Locale.ROOT)))
				.findFirst().orElse(null);
		if (shared == null) {
			System.out.println("  (ningun emote propio choca con Discord, nada que comprobar)");
		} else {
			String ours = EmoteCatalog.builtinInsert(shared);
			String theirs = EmoteCatalog.discordInsert(shared.toLowerCase(Locale.ROOT));
			System.out.println("choque de muestra: :" + shared + ": (nuestro) vs :"
					+ shared.toLowerCase(Locale.ROOT) + ": (" + theirs + ")");
			check("escrito exacto sale el NUESTRO",
					EmoteCatalog.expandShortcodes(":" + shared + ":"), ours);
			// Writing it the Discord way must not give ours. With the native emojis
			// off (the default) nothing is expanded, which is also not ours.
			String lowered = EmoteCatalog.expandShortcodes(":" + shared.toLowerCase(Locale.ROOT) + ":");
            check("escrito como Discord NO sale el nuestro", lowered.equals(ours), false);
		}

		System.out.println(fails == 0 ? "TODO OK" : fails + " FALLAN");
		if (fails > 0) System.exit(1);
	}
}
