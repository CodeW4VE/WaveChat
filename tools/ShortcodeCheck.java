import xyz.w4ve.wavemotes.client.EmoteCatalog;

/**
 * The :name: of signs and books. The important part is not that it expands, it
 * is that it does NOT expand what it should not: a sign with a time on it
 * cannot end up with a glyph.
 */
public class ShortcodeCheck {
	static int fails = 0;
	static void check(String what, Object got, Object expected) {
		boolean ok = String.valueOf(got).equals(String.valueOf(expected));
		if (!ok) fails++;
		System.out.println((ok ? "  OK    " : "  FALLA ") + what + ": " + got
				+ (ok ? "" : " (esperaba " + expected + ")"));
	}
	public static void main(String[] args) {
		EmoteCatalog.load();
		String eyes = EmoteCatalog.discordInsert("eyes");
		String customEyes = EmoteCatalog.builtinInsert("EyEs");
		check("native eyes has bundled art", xyz.w4ve.wavemotes.client.EmojiArt.covers(eyes), true);
		check("native eyes when all native emojis are enabled",
				EmoteCatalog.expandShortcodes(":eyes:", true, true, java.util.Set.of()), eyes);
		check("exact custom spelling stays custom",
				EmoteCatalog.expandShortcodes(":EyEs:", true, true, java.util.Set.of()), customEyes);
		check("individually enabled eyes expands with global native emojis off",
				EmoteCatalog.expandShortcodes(":eyes:", true, false, java.util.Set.of("eyes")), eyes);
		check("individually enabled skull expands too",
				EmoteCatalog.expandShortcodes(":skull:", true, false, java.util.Set.of("skull")),
				EmoteCatalog.discordInsert("skull"));
		check("disabled native emoji stays literal",
				EmoteCatalog.expandShortcodes(":eyes:", true, false, java.util.Set.of()), ":eyes:");
		check("both eyes coexist in one message",
				EmoteCatalog.expandShortcodes(":eyes: :EyEs:", true, false, java.util.Set.of("eyes")),
				eyes + " " + customEyes);
		EmoteCatalog.mergeDynamic(java.util.Map.of("eyes", 0xE004));
		check("lowercase manifest alias cannot steal native eyes",
				EmoteCatalog.expandShortcodes(":eyes:", true, true, java.util.Set.of()), eyes);
		System.out.println("catalogo: " + EmoteCatalog.builtinSize() + " emotes propios");

		check("texto sin dos puntos, intacto", EmoteCatalog.expandShortcodes("hola mundo"), "hola mundo");
		check("null no revienta", EmoteCatalog.expandShortcodes(null), null);
		check("vacio", EmoteCatalog.expandShortcodes(""), "");
		check("una hora NO es un emote", EmoteCatalog.expandShortcodes("nos vemos 10:30:00"), "nos vemos 10:30:00");
		check("nombre inventado se deja", EmoteCatalog.expandShortcodes("esto :noexiste_jamas: aqui"),
				"esto :noexiste_jamas: aqui");
		check("dos puntos sueltos", EmoteCatalog.expandShortcodes("mira: esto"), "mira: esto");

		check("guardado se expande solo en chat/DM",
				EmoteCatalog.expandSavedShortcodes("mira :SavedTest: ahora",
						java.util.Map.of("SavedTest", "123456789012345678.gif")),
				"mira :SavedTest: [dmo:123456789012345678.gif] ahora");
		check("guardado no ensucia carteles/libros",
				EmoteCatalog.expandShortcodes(":SavedTest:"), ":SavedTest:");
		EmoteCatalog.Entry saved = new EmoteCatalog.Entry("SavedTest",
				":SavedTest: [dmo:123456789012345678.gif]", true);
		check("sugerencia conserva archivo para miniatura", saved.savedExternalFile(),
				"123456789012345678.gif");

		// With a real emote from the catalog, if there is one.
		java.util.List<String> names = EmoteCatalog.builtinNames();
		if (!names.isEmpty()) {
			String name = names.get(0);
			String glyph = EmoteCatalog.builtinInsert(name);
			check("un emote real se expande", EmoteCatalog.expandShortcodes("a :" + name + ": b"),
					"a " + glyph + " b");
			check("dos veces en la misma linea",
					EmoteCatalog.expandShortcodes(":" + name + "::" + name + ":"), glyph + glyph);
			check("mezclado con texto que no expande",
					EmoteCatalog.expandShortcodes("12:00 :" + name + ": :nope:"),
					"12:00 " + glyph + " :nope:");
		} else {
			System.out.println("  (sin emotes cargados fuera del juego, se salta esa parte)");
		}
		System.out.println(fails == 0 ? "\nTODO OK" : "\n" + fails + " FALLARON");
		System.exit(fails == 0 ? 0 : 1);
	}
}
