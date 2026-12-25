import xyz.w4ve.wavemotes.client.CommandMessage;
import xyz.w4ve.wavemotes.client.CommunityEmoteCodec;
import xyz.w4ve.wavemotes.client.EmoteCatalog;

/**
 * Emotes inside /msg, /tell, /w and company. As with signs, what matters most is
 * what must NOT change: a player name, a selector or the arguments of any other
 * command. One glyph in the wrong place and the command stops working.
 */
public class CommandMessageCheck {
	static int fails = 0;
	static void check(String what, Object got, Object expected) {
		boolean ok = String.valueOf(got).equals(String.valueOf(expected));
		if (!ok) fails++;
		System.out.println((ok ? "  OK    " : "  FALLA ") + what + ": " + got
				+ (ok ? "" : " (esperaba " + expected + ")"));
	}

	public static void main(String[] args) {
		System.out.println("donde empieza el texto libre");
		check("/msg", CommandMessage.inChatLine("/msg Pyra hola"), 10);
		check("/tell", CommandMessage.inChatLine("/tell Pyra hola"), 11);
		check("/w", CommandMessage.inChatLine("/w Pyra hola"), 8);
		check("/me sin destinatario", CommandMessage.inChatLine("/me saluda"), 4);
		check("/teammsg", CommandMessage.inChatLine("/teammsg hola"), 9);
		check("/tm", CommandMessage.inChatLine("/tm hola"), 4);
		check("/say", CommandMessage.inChatLine("/say hola"), 5);
		check("/r (el de WaveChat)", CommandMessage.inChatLine("/r hola"), 3);
		check("texto aun vacio = fin de linea", CommandMessage.inChatLine("/msg Pyra "), 10);
		check("espacios delante", CommandMessage.inChatLine("  /msg Pyra hola"), 12);
		check("selector con espacios y comillas",
				CommandMessage.inChatLine("/w @a[name=\"x ]y\", limit=1] hola"), 28);
		check("selector con llaves anidadas",
				CommandMessage.inChatLine("/msg @p[nbt={a:[1]}] hola"), 21);
		check("selector sin corchetes", CommandMessage.inChatLine("/msg @r hola"), 8);
		check("UUID", CommandMessage.inChatLine("/msg 466a0fbd-7b87-431c-ab58-c1887f577deb hola"), 42);
		check("sin comando de texto (/tp)", CommandMessage.inChatLine("/tp :sob: 0 0"), -1);
		check("sin destinatario todavia", CommandMessage.inChatLine("/msg Pyra"), -1);
		check("solo el comando", CommandMessage.inChatLine("/msg"), -1);
		check("solo el comando y espacio", CommandMessage.inChatLine("/msg "), -1);
		check("doble espacio no es un destinatario", CommandMessage.inChatLine("/msg  Pyra hola"), -1);
		check("selector aun abierto", CommandMessage.inChatLine("/msg @a[name=x hola"), -1);
		check("mayusculas: brigadier no las reconoce", CommandMessage.inChatLine("/MSG Pyra hola"), -1);
		check("prefijo de otro comando (/message)", CommandMessage.inChatLine("/message Pyra hola"), -1);
		check("chat normal no es comando", CommandMessage.inChatLine("hola /msg"), -1);
		check("null", CommandMessage.inChatLine(null), -1);
		check("sendCommand llega sin barra", CommandMessage.inCommand("msg Pyra hola"), 9);
		check("sendCommand de otro comando", CommandMessage.inCommand("give Pyra :sob:"), -1);

		System.out.println("shortcode cerrado");
		check("cerrado", CommandMessage.endsWithShortcode("hola :sob:"), true);
		check("a medias", CommandMessage.endsWithShortcode("hola :so"), false);
		check("una hora", CommandMessage.endsWithShortcode("a las 10:30:"), false);

		System.out.println("solo cambia el texto libre");
		check("mapText cambia solo desde el inicio",
				CommandMessage.mapText("/msg Pyra :x:", 10, s -> s.toUpperCase()), "/msg Pyra :X:");
		check("mapText con -1 deja todo", CommandMessage.mapText("/tp :x:", -1, s -> "ROTO"), "/tp :x:");
		check("mapText con texto vacio", CommandMessage.mapText("/msg Pyra ", 10, s -> "ROTO"), "/msg Pyra ");

		EmoteCatalog.load();
		String sob = EmoteCatalog.discordInsert("sob");
		check("sob trae su emoji", sob != null && !sob.isEmpty(), true);
		check("/msg con emoji nativo (todo encendido)",
				CommandMessage.mapText("/msg Pyra :sob:", CommandMessage.inChatLine("/msg Pyra :sob:"),
						s -> EmoteCatalog.expandShortcodes(s, true, true, java.util.Set.of())),
				"/msg Pyra " + sob);

		java.util.List<String> names = EmoteCatalog.builtinNames();
		if (!names.isEmpty()) {
			String name = names.get(0);
			String glyph = EmoteCatalog.builtinInsert(name);
			String code = ":" + name + ":";
			System.out.println("con un emote real (" + code + ")");
			check("/msg expande el mensaje", EmoteCatalog.expandOutgoing("/msg Pyra hola " + code),
					"/msg Pyra hola " + glyph);
			check("/w con selector", EmoteCatalog.expandOutgoing("/w @a[name=x, limit=1] " + code + " ok"),
					"/w @a[name=x, limit=1] " + glyph + " ok");
			check("/me", EmoteCatalog.expandOutgoing("/me " + code), "/me " + glyph);
			check("un nombre que parece shortcode NO se toca",
					EmoteCatalog.expandOutgoing("/msg " + code + " " + code), "/msg " + code + " " + glyph);
			check("/tp no se toca", EmoteCatalog.expandOutgoing("/tp " + code), "/tp " + code);
			check("chat normal sigue igual", EmoteCatalog.expandOutgoing("hola " + code), "hola " + glyph);

			int cp = glyph.codePointAt(0);
			CommunityEmoteCodec.install(java.util.Map.of(name, cp));
			String wire = "msg Pyra " + glyph;
			check("al cable va legible para vanilla",
					CommandMessage.mapText(wire, CommandMessage.inCommand(wire), CommunityEmoteCodec::readable),
					"msg Pyra " + code);
			String other = "give " + glyph;
			check("otros comandos no se reescriben al cable",
					CommandMessage.mapText(other, CommandMessage.inCommand(other), CommunityEmoteCodec::readable),
					other);
		} else {
			System.out.println("  (sin emotes cargados fuera del juego, se salta esa parte)");
		}
		System.out.println(fails == 0 ? "\nTODO OK" : "\n" + fails + " FALLARON");
		System.exit(fails == 0 ? 0 : 1);
	}
}
