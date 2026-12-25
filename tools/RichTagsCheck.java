import net.minecraft.network.chat.Component;
import xyz.w4ve.wavemotes.client.reply.RichTags;

/**
 * The mentions: that they get painted, that what is not a mention is left
 * alone, and that a message with no mentions comes back UNTOUCHED (this is
 * called for every chat line).
 */
public class RichTagsCheck {
	static int fails = 0;
	static void check(String what, Object got, Object expected) {
		boolean ok = String.valueOf(got).equals(String.valueOf(expected));
		if (!ok) fails++;
		System.out.println((ok ? "  OK    " : "  FALLA ") + what + ": " + got
				+ (ok ? "" : " (esperaba " + expected + ")"));
	}

	public static void main(String[] args) {
		System.out.println("== mensajes sin menciones: se devuelven intactos ==");
		Component plain = Component.literal("hola que tal");
		check("mismo objeto", RichTags.decorate(plain) == plain, true);
		Component noAt = Component.literal("correo sin arroba");
		check("sin arroba, mismo objeto", RichTags.decorate(noAt) == noAt, true);

		System.out.println("== una mencion desconocida no finge ser un ping ==");
		Component one = Component.literal("oye @Hugo mira esto");
		Component out = RichTags.decorate(one);
		check("texto intacto", out.getString(), "oye @Hugo mira esto");
		check("mismo objeto", out == one, true);
		String colored = null;
		for (Component part : out.toFlatList()) {
			if (part.getString().equals("@Hugo")) {
				colored = String.valueOf(part.getStyle().getColor());
			}
		}
		check("la mencion queda sin color artificial", colored == null, true);

		System.out.println("== varias menciones en la misma linea ==");
		Component two = RichTags.decorate(Component.literal("@a y @b"));
		check("texto intacto", two.getString(), "@a y @b");

		System.out.println("== un arroba suelto no es mencion ==");
		Component lone = Component.literal("mira @ eso");
		check("no se toca", RichTags.decorate(lone) == lone, true);

		System.out.println("== nombres imposibles no cuelan ==");
		Component bad = Component.literal("@nombre-con-guion");
		check("solo coge la parte valida", RichTags.decorate(bad).getString(), "@nombre-con-guion");
		Component dotted = Component.literal("@.huevito");
		check("username con punto sobrevive", RichTags.decorate(dotted).getString(), "@.huevito");

		System.out.println(fails == 0 ? "\nTODO OK" : "\n" + fails + " FALLARON");
		System.exit(fails == 0 ? 0 : 1);
	}
}
