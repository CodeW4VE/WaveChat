import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import xyz.w4ve.wavemotes.client.media.ChatMedia;
import xyz.w4ve.wavemotes.server.PlainSpoilers;

/**
 * Spoiler pictures (21-dic): `[spoil:...]` becomes covered marker lines, one
 * click opens them, a resize keeps them spoilers, and a player without the mod
 * reads `[spoiler]` instead of the text or the picture.
 */
public class SpoilerPictureCheck {
	static int fails = 0;

	static void check(String what, Object got, Object expected) {
		boolean ok = got == null ? expected == null : got.equals(expected);
		if (!ok) fails++;
		System.out.println((ok ? "  OK   " : "  FALLA") + " " + what + ": " + got
				+ (ok ? "" : " (esperaba " + expected + ")"));
	}

	static java.util.List<ChatMedia.Marker> markersOf(Component c) {
		java.util.List<ChatMedia.Marker> out = new java.util.ArrayList<>();
		for (Component part : c.getSiblings()) {
			ChatMedia.Marker m = ChatMedia.markerOf(part.getVisualOrderText());
			if (m != null) out.add(m);
		}
		return out;
	}

	public static void main(String[] args) {
		System.out.println("== una foto con spoiler y una normal en la misma linea ==");
		Component in = Component.literal("look [img:cat1.png:64x64] [spoil:sp0iler.png:64x64]");
		check("hasToken ve el spoiler solo", ChatMedia.hasToken("x [spoil:a.png:9x9]"), true);
		Component out = ChatMedia.expand(in, 320, 9, 100, 10);
		var ms = markersOf(out);
		long normal = ms.stream().filter(m -> !m.spoiler()).count();
		long hidden = ms.stream().filter(ChatMedia.Marker::spoiler).count();
		check("lineas de la foto normal", normal > 0, true);
		check("lineas del spoiler", hidden > 0, true);
		check("el spoiler es la foto sp0iler.png",
				ms.stream().filter(ChatMedia.Marker::spoiler).allMatch(m -> m.id().equals("sp0iler.png")), true);
		check("el texto del token no queda a la vista", out.getString().contains("[spoil:"), false);

		ChatMedia.Marker cover = ms.stream().filter(ChatMedia.Marker::spoiler).findFirst().orElseThrow();
		ChatMedia.Marker plain = ms.stream().filter(m -> !m.spoiler()).findFirst().orElseThrow();
		System.out.println("== clic ==");
		check("tapado al llegar", ChatMedia.covered(cover), true);
		check("una foto normal nunca esta tapada", ChatMedia.covered(plain), false);
		check("clic en una normal no se gasta en destapar", ChatMedia.reveal(plain), false);
		check("el primer clic destapa", ChatMedia.reveal(cover), true);
		check("ya no esta tapado", ChatMedia.covered(cover), false);
		check("el segundo clic ya no destapa (abre la foto como siempre)", ChatMedia.reveal(cover), false);

		System.out.println("== redimensionar conserva el spoiler ==");
		FormattedCharSequence resized = ChatMedia.markerLine("other.png", 40, 40, 0, 5, true);
		ChatMedia.Marker again = ChatMedia.markerOf(resized);
		check("sigue siendo spoiler", again != null && again.spoiler(), true);
		check("y tapado (otra foto, nadie la abrio)", ChatMedia.covered(again), true);
		check("la firma vieja de markerLine da una normal",
				ChatMedia.markerOf(ChatMedia.markerLine("x.png", 40, 40, 0, 5)).spoiler(), false);

		System.out.println("== jugador sin el mod ==");
		check("texto", PlainSpoilers.hide("the end: ||Bruce dies|| ok"), "the end: [spoiler] ok");
		check("foto", PlainSpoilers.hide("look [img:a.png:9x9] [spoil:b.png:9x9]"), "look [img:a.png:9x9] [spoiler]");
		check("un || suelto queda", PlainSpoilers.hide("a || b"), "a || b");
		check("sin nada, el mismo texto", PlainSpoilers.hide("hola"), "hola");
		check("spoiler con salto de linea", PlainSpoilers.hide("||a\nb||"), "[spoiler]");

		System.out.println(fails == 0 ? "SpoilerPictureCheck: todo OK" : "SpoilerPictureCheck: " + fails + " FALLAN");
		if (fails > 0) System.exit(1);
	}
}
