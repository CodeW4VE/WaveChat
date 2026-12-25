import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

import xyz.w4ve.wavemotes.client.reply.ChatRich;

import java.util.ArrayList;
import java.util.List;

/**
 * Labels, markdown and spoilers in a chat line.
 *
 * <p>What matters is not only that it paints: it is that it does NOT paint what
 * it should not. A file called {@code my_new_mod.jar} cannot come out half in
 * italics, and the image tokens have to survive untouched, because
 * {@code ChatMedia.expand} finds them by position over the flat text.
 */
public class ChatRichCheck {
	static int fails = 0;

	static void check(String what, Object got, Object expected) {
		boolean ok = String.valueOf(got).equals(String.valueOf(expected));
		if (!ok) fails++;
		System.out.println((ok ? "  OK    " : "  FALLA ") + what + ": " + got
				+ (ok ? "" : "\n          esperaba " + expected));
	}

	/** The visible text, which is what the person reads. */
	static String flat(Component c) {
		return c.getString();
	}

	/** Runs of the component as "text|style", to see what got painted. */
	static List<String> runs(Component c) {
		List<String> out = new ArrayList<>();
		c.visit((style, text) -> {
			StringBuilder tags = new StringBuilder();
			if (style.isBold()) tags.append("b");
			if (style.isItalic()) tags.append("i");
			if (style.isUnderlined()) tags.append("u");
			if (style.isStrikethrough()) tags.append("s");
			if (style.getColor() != null) tags.append("c");
			if (style.getInsertion() != null) tags.append("K");
			out.add(text + "|" + tags);
			return java.util.Optional.empty();
		}, Style.EMPTY);
		return out;
	}

	/** Insertion key of a run, to prove two spoilers are not the same one. */
	static String key(Component c, int run) {
		List<String> keys = new ArrayList<>();
		c.visit((style, text) -> {
			keys.add(String.valueOf(style.getInsertion()));
			return java.util.Optional.empty();
		}, Style.EMPTY);
		return keys.get(run);
	}

	static Component say(String text) {
		return ChatRich.decorate(Component.literal(text));
	}

	/** What the renderer would draw, with the unopened spoilers scrambled. */
	static String drawn(Component c) {
		FormattedCharSequence masked = ChatRich.mask(c.getVisualOrderText());
		StringBuilder out = new StringBuilder();
		masked.accept((index, style, codePoint) -> {
			out.appendCodePoint(style.isObfuscated() ? '?' : codePoint);
			return true;
		});
		return out.toString();
	}

	public static void main(String[] args) {
		System.out.println("-- las etiquetas del puente --");
		check("el texto no cambia", flat(say("[sticker] Peepo Hug")), "[sticker] Peepo Hug");
		check("la etiqueta se pinta aparte", runs(say("[sticker] Peepo Hug")),
				List.of("[sticker]|ic", " Peepo Hug|"));
		check("una etiqueta en medio", runs(say("miren esto [file] mod.jar (2.3 MB)")),
				List.of("miren esto |", "[file]|ic", " mod.jar (2.3 MB)|"));
		check("un corchete cualquiera NO es etiqueta", runs(say("[esto] no es una etiqueta")),
				List.of("[esto] no es una etiqueta|"));

		System.out.println("\n-- markdown --");
		check("negrita", flat(say("**hola**")), "hola");
		check("negrita pintada", runs(say("**hola**")), List.of("hola|b"));
		check("cursiva", runs(say("*hola*")), List.of("hola|i"));
		check("tachado", runs(say("~~hola~~")), List.of("hola|s"));
		check("subrayado", runs(say("__hola__")), List.of("hola|u"));
		check("negrita y cursiva", runs(say("***hola***")), List.of("hola|bi"));
		check("codigo", runs(say("`/tp 0 64 0`")), List.of("/tp 0 64 0|c"));
		check("negrita en una frase", runs(say("esto es **importante** ya")),
				List.of("esto es |", "importante|b", " ya|"));
		check("anidado", runs(say("**muy *muy* fuerte**")),
				List.of("muy |b", "muy|bi", " fuerte|b"));
		// Quotes and headings are NOT painted: see appendPlain. They cost the closing
		// bracket of every name in chat and nobody had used one in eleven days.
		check("una cita se deja tal cual", runs(say("> lo dijo el")), List.of("> lo dijo el|"));
		check("y un titulo tambien", runs(say("# aviso")), List.of("# aviso|"));

		System.out.println("\n-- lo que NO se toca --");
		check("un nombre con guiones bajos", runs(say("mi_nuevo_mod.jar")),
				List.of("mi_nuevo_mod.jar|"));
		check("una multiplicacion", runs(say("2*3*4 = 24")), List.of("2*3*4 = 24|"));
		check("un asterisco suelto", runs(say("mira *esto")), List.of("mira *esto|"));
		check("el token de imagen intacto", flat(say("mira [img:a1b2c3d4.png:400x300]")),
				"mira [img:a1b2c3d4.png:400x300]");
		check("y el de emote guardado", flat(say(":hehe: [dmo:123456789.gif]")),
				":hehe: [dmo:123456789.gif]");
		check("una hora no es cursiva", runs(say("nos vemos 10:30")), List.of("nos vemos 10:30|"));
		check("texto pelado se devuelve igual",
				ChatRich.decorate(Component.literal("hola que tal")).getString(), "hola que tal");

		System.out.println("\n-- una linea de chat de verdad (regresion) --");
		// Reported in game: names lost their closing bracket. A chat line is
		// "<name> text", the name has its own colour, so the run after it starts
		// with "> " and the quote rule ate it. Whatever else changes, this must hold.
		check("el nombre conserva su cierre", flat(say("<lucasdr88> calajo no traje la shulker")),
				"<lucasdr88> calajo no traje la shulker");
		check("y no se repinta nada", runs(say("<lucasdr88> hola")),
				List.of("<lucasdr88> hola|"));
		check("con el prefijo del puente", flat(say("[dc] <kades_> um what happened")),
				"[dc] <kades_> um what happened");
		check("una flecha suelta sigue ahi", flat(say("mira > eso")), "mira > eso");
		check("y una almohadilla tambien", flat(say("# 1 en la lista")), "# 1 en la lista");

		System.out.println("\n-- spoilers --");
		ChatRich.forgetRevealed();
		Component spoiler = say("el final es ||que muere||");
		check("las barras desaparecen", flat(spoiler), "el final es que muere");
		check("y el contenido queda marcado", runs(spoiler),
				List.of("el final es |", "que muere|cK"));
		check("sin abrir, no se lee", drawn(spoiler), "el final es ?????????");
		check("hay algo escondido", ChatRich.hasHidden(spoiler.getVisualOrderText()), true);
		check("un clic lo abre", ChatRich.reveal(spoiler.getVisualOrderText()), true);
		check("y ya se lee", drawn(spoiler), "el final es que muere");
		check("el segundo clic no encuentra nada",
				ChatRich.reveal(spoiler.getVisualOrderText()), false);

		// Two spoilers in one message get two keys, but the click works on the WHOLE
		// line: there is no way to know which run the pointer landed on, and opening
		// half a sentence would be worse than opening it all.
		Component two = say("||uno|| y ||dos||");
		check("cada spoiler lleva su propia clave", key(two, 0).equals(key(two, 2)), false);
		check("sin abrir no se lee ninguno", drawn(two), "??? y ???");
		ChatRich.reveal(two.getVisualOrderText());
		check("un clic abre los de esa linea", drawn(two), "uno y dos");

		System.out.println("\n-- mezclado, que es como llega de verdad --");
		Component real = say("[forwarded] miren **esto** [img:a1b2c3d4.png:400x300]");
		check("etiqueta + markdown + token", flat(real),
				"[forwarded] miren esto [img:a1b2c3d4.png:400x300]");
		check("y cada trozo con lo suyo", runs(real),
				List.of("[forwarded]|ic", " miren |", "esto|b", " [img:a1b2c3d4.png:400x300]|"));

		System.out.println(fails == 0 ? "\nTODO OK" : "\n" + fails + " FALLAN");
		if (fails > 0) System.exit(1);
	}
}
