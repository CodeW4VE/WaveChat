import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import xyz.w4ve.wavemotes.client.media.ChatMedia;

/** The [emo:...] token of emotes from other Discord servers. */
public class ExternalEmoteCheck {
	static int fails = 0;
	static void check(String what, Object got, Object expected) {
		boolean ok = String.valueOf(got).equals(String.valueOf(expected));
		if (!ok) fails++;
		System.out.println((ok ? "  OK    " : "  FALLA ") + what + ": " + got
				+ (ok ? "" : " (esperaba " + expected + ")"));
	}

	/** Walks the component and returns the mark of the first piece that carries one. */
	static String markOf(Component c) {
		String[] found = {null};
		c.visit((style, text) -> {
			String ins = style.getInsertion();
			if (found[0] == null && ins != null
					&& (ins.startsWith("wc:emo:") || ins.startsWith("wc:dmo:"))) {
				found[0] = ins;
			}
			return java.util.Optional.empty();
		}, Style.EMPTY);
		return found[0];
	}

	public static void main(String[] args) {
		System.out.println("== sin token, no se toca ==");
		Component plain = Component.literal("hola");
		check("mismo objeto", ChatMedia.expandEmotes(plain) == plain, true);

		System.out.println("== un emote externo ==");
		Component one = Component.literal("mira :pepe: [emo:abc123.png] final");
		Component out = ChatMedia.expandEmotes(one);
		check("el token desaparece", out.getString().contains("[emo:"), false);
		check("el :nombre: de delante tambien", out.getString().contains(":pepe:"), false);
		check("el resto del texto queda", out.getString().contains("final"), true);
		check("la marca lleva el archivo", markOf(out), "wc:emo:abc123.png");
		check("deja un hueco", out.getString().contains("    "), true);

		System.out.println("== conserva ID y expande un emote guardado ==");
		Component identified = ChatMedia.expandEmotes(
				Component.literal(":stolen: [emo:abc123.gif:123456789012345678]"));
		check("marca con archivo, id y nombre", markOf(identified),
				"wc:emo:abc123.gif:123456789012345678:stolen");
		Component saved = ChatMedia.expandEmotes(
				Component.literal(":stolen: [dmo:123456789012345678.gif]"));
		check("guardado usa CDN", markOf(saved),
				"wc:dmo:123456789012345678.gif:stolen");
		final Style[] savedStyle = {null};
		saved.visit((style, text) -> {
			if (style.getInsertion() != null) savedStyle[0] = style;
			return java.util.Optional.empty();
		}, Style.EMPTY);
		ChatMedia.ExternalEmote meta = ChatMedia.externalEmoteOf(savedStyle[0]);
		check("id recuperable", meta.id(), "123456789012345678");
		check("animado recuperable", meta.animated(), true);

		System.out.println("== dos emotes distintos en la misma linea ==");
		Component two = ChatMedia.expandEmotes(
				Component.literal("[emo:aaa.png] y [emo:bbb.gif]"));
		check("ninguno queda como texto", two.getString().contains("[emo:"), false);

		System.out.println("== basura: no se convierte en nada raro ==");
		Component bad = Component.literal("[emo:../../etc/passwd]");
		check("una ruta no cuela", ChatMedia.expandEmotes(bad).getString(),
				"[emo:../../etc/passwd]");
		Component empty = Component.literal("[emo:]");
		check("token vacio se queda", ChatMedia.expandEmotes(empty).getString(), "[emo:]");

		System.out.println(fails == 0 ? "\nTODO OK" : "\n" + fails + " FALLARON");
		System.exit(fails == 0 ? 0 : 1);
	}
}
