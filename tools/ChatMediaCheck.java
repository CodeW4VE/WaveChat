import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.FormattedCharSequence;
import xyz.w4ve.wavemotes.client.media.ChatMedia;

/** Image token check: expansion into marker lines and reading of the mark. */
public class ChatMediaCheck {
	static int fails = 0;

	static void check(String what, Object got, Object expected) {
		boolean ok = got == null ? expected == null : got.equals(expected);
		if (!ok) fails++;
		System.out.println((ok ? "  OK   " : "  FALLA") + " " + what + ": " + got
				+ (ok ? "" : " (esperaba " + expected + ")"));
	}

	/** Walks the lines of the expanded component reading the mark of each one. */
	static java.util.List<ChatMedia.Marker> markersOf(Component c) {
		java.util.List<ChatMedia.Marker> out = new java.util.ArrayList<>();
		for (String line : c.getString().split("\n", -1)) {
			// We rebuild the line with its style exactly as the renderer will see it.
			// (In the game this is done by the chat wrap.)
		}
		// More reliable: walk the tree and pull the mark out of each marker child.
		for (Component part : c.getSiblings()) {
			FormattedCharSequence seq = part.getVisualOrderText();
			ChatMedia.Marker m = ChatMedia.markerOf(seq);
			if (m != null) {
				out.add(m);
			}
		}
		return out;
	}

	public static void main(String[] args) {
		int chatWidth = 320;
		int lineHeight = 9;

		System.out.println("== Mensaje sin token: no se toca ==");
		Component plain = Component.literal("hola que tal");
		check("mismo objeto", ChatMedia.expand(plain, chatWidth, lineHeight, 100, 10) == plain, true);

		System.out.println("== 640x360 en chat de 320 con tope de 10 lineas (90 px) ==");
		Component msg = Component.literal("mira [img:abc123.gif:640x360] esto");
		Component out = ChatMedia.expand(msg, chatWidth, lineHeight, 100, 10);
		java.util.List<ChatMedia.Marker> ms = markersOf(out);
		check("hay marcadores", ms.size() > 0, true);
		if (!ms.isEmpty()) {
			ChatMedia.Marker first = ms.get(0);
			// 640x360 fits the width (320) but that would be 180 tall > 90, so height
			// rules: 90 tall and 160 wide.
			check("ancho mostrado", first.width(), 160);
			check("alto mostrado", first.height(), 90);
			check("lineas", first.lines(), 10);
			check("marcadores generados", ms.size(), 10);
			boolean ordenados = true;
			for (int i = 0; i < ms.size(); i++) {
				if (ms.get(i).line() != i || !ms.get(i).id().equals("abc123.gif")) {
					ordenados = false;
				}
			}
			check("franjas 0..n-1 en orden y con el id", ordenados, true);
		}
		check("el texto de alrededor sobrevive", out.getString().contains("mira ") && out.getString().contains(" esto"), true);
		check("el token ya no se ve", out.getString().contains("[img:"), false);

		System.out.println("== URL clicable y token en estilos separados ==");
		MutableComponent splitUrl = Component.literal("[dc] <tvtvirus> ")
				.append(Component.literal("https://klipy.com/gifs/writing-fire-7")
						.withStyle(ChatFormatting.UNDERLINE))
				.append(Component.literal(" [img:fire.gif:386x480]"));
		Component splitOut = ChatMedia.expand(splitUrl, chatWidth, lineHeight, 100, 10);
		check("la URL asociada se oculta", splitOut.getString().contains("klipy.com"), false);
		check("los marcadores sobreviven", markersOf(splitOut).size() > 0, true);

		System.out.println("== Escala del jugador al 50% ==");
		java.util.List<ChatMedia.Marker> half = markersOf(ChatMedia.expand(msg, chatWidth, lineHeight, 50, 10));
		if (!half.isEmpty()) {
			check("ancho a la mitad", half.get(0).width(), 80);
			check("alto a la mitad", half.get(0).height(), 45);
			check("lineas", half.get(0).lines(), 5);
		}

		System.out.println("== Imagen chica: no se agranda de mas ==");
		Component small = Component.literal("[img:x.png:32x32]");
		java.util.List<ChatMedia.Marker> sm = markersOf(ChatMedia.expand(small, chatWidth, lineHeight, 100, 10));
		if (!sm.isEmpty()) {
			check("ancho", sm.get(0).width(), 32);
			check("alto", sm.get(0).height(), 32);
			check("lineas", sm.get(0).lines(), 4);
		}

		System.out.println("== Dos imagenes en un mensaje ==");
		Component two = Component.literal("[img:a.png:32x32] y [img:b.png:32x32]");
		java.util.List<ChatMedia.Marker> tw = markersOf(ChatMedia.expand(two, chatWidth, lineHeight, 100, 10));
		check("marcadores en total", tw.size(), 8);
		check("primer id", tw.get(0).id(), "a.png");
		check("ultimo id", tw.get(tw.size() - 1).id(), "b.png");

		System.out.println("== Token dentro de texto con formato ==");
		MutableComponent styled = Component.literal("rojo ").withStyle(ChatFormatting.RED)
				.append(Component.literal("[img:c.png:32x32]"));
		java.util.List<ChatMedia.Marker> st = markersOf(ChatMedia.expand(styled, chatWidth, lineHeight, 100, 10));
		check("se expande igual", st.size(), 4);

		System.out.println("== Token invalido: se deja como texto ==");
		Component bad = Component.literal("[img:../../etc/passwd:10x10]");
		check("no se toca", ChatMedia.expand(bad, chatWidth, lineHeight, 100, 10).getString(), bad.getString());

		System.out.println(fails == 0 ? "\nTODO OK" : "\n" + fails + " COMPROBACIONES FALLARON");
		System.exit(fails == 0 ? 0 : 1);
	}
}
