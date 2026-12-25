import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import xyz.w4ve.wavemotes.client.reply.ChatLinks;

/**
 * Clickable links in chat: that the real ones are caught, that the ones that
 * are not are NOT caught, that the text comes out untouched and that tricky
 * URLs get dropped.
 */
public class ChatLinksCheck {
	static int fails = 0;

	static void check(String what, Object got, Object expected) {
		boolean ok = String.valueOf(got).equals(String.valueOf(expected));
		if (!ok) fails++;
		System.out.println((ok ? "  OK    " : "  FALLA ") + what + ": " + got
				+ (ok ? "" : " (esperaba " + expected + ")"));
	}

	/** The URL of the first clickable piece, or null. */
	static String linkOf(Component c) {
		for (Component part : c.toFlatList()) {
			ClickEvent ev = part.getStyle().getClickEvent();
			if (ev != null && ev.getAction() == ClickEvent.Action.OPEN_URL) {
				return ev.getValue();
			}
		}
		return null;
	}

	static int links(Component c) {
		int n = 0;
		for (Component part : c.toFlatList()) {
			ClickEvent ev = part.getStyle().getClickEvent();
			if (ev != null && ev.getAction() == ClickEvent.Action.OPEN_URL) {
				n++;
			}
		}
		return n;
	}

	static Component decorate(String s) {
		return ChatLinks.apply(Component.literal(s));
	}

	public static void main(String[] args) {
		// The link HoverEvent touches the vanilla registries: without this you get
		// "Not bootstrapped" when building the first style.
		net.minecraft.SharedConstants.tryDetectVersion();
		net.minecraft.server.Bootstrap.bootStrap();

		System.out.println("== mensajes sin links: se devuelven intactos ==");
		Component plain = Component.literal("hola que tal");
		check("mismo objeto", ChatLinks.apply(plain) == plain, true);
		Component version = Component.literal("wavechat-3.5.0+1.21.jar instalado");
		check("una version no es un link", links(ChatLinks.apply(version)), 0);
		Component file = Component.literal("mira el archivo config.json y el mapa.dat");
		check("archivo.json no es un link", links(ChatLinks.apply(file)), 0);
		Component hour = Component.literal("nos vemos a las 10:30:00");
		check("una hora no es un link", links(ChatLinks.apply(hour)), 0);
		Component mail = Component.literal("escribime a fulano@gmail.com");
		check("un correo no se linkifica", links(ChatLinks.apply(mail)), 0);

		System.out.println("== el caso real de kades ==");
		String real = "https://discord.com/channels/614934109751345153/1523431209223454810";
		Component out = decorate("mira esto " + real);
		check("texto intacto", out.getString(), "mira esto " + real);
		check("un solo link", links(out), 1);
		check("url completa", linkOf(out), real);

		System.out.println("== formas de escribir un link ==");
		check("sin esquema", linkOf(decorate("entra a mine.w4ve.xyz/dl/")),
				"https://mine.w4ve.xyz/dl/");
		check("con www", linkOf(decorate("www.google.com")), "https://www.google.com");
		check("invite de discord", linkOf(decorate("discord.gg/abcdef")),
				"https://discord.gg/abcdef");
		check("http se respeta", linkOf(decorate("http://ejemplo.com/x")),
				"http://ejemplo.com/x");
		check("dos links en la linea", links(decorate("a.com y b.net")), 2);

		System.out.println("== puntuacion pegada al final ==");
		check("punto final fuera", linkOf(decorate("mira google.com.")), "https://google.com");
		check("coma fuera", linkOf(decorate("google.com, gracias")), "https://google.com");
		check("parentesis sin abrir fuera", linkOf(decorate("(ver google.com)")),
				"https://google.com");
		check("parentesis propio dentro",
				linkOf(decorate("https://es.wikipedia.org/wiki/Cosa_(tema)")),
				"https://es.wikipedia.org/wiki/Cosa_(tema)");

		System.out.println("== lo que NO se abre (esto es lo que importa) ==");
		check("javascript:", links(decorate("javascript:alert(1)")), 0);
		check("file:", links(decorate("file:///etc/passwd")), 0);
		check("data:", links(decorate("data:text/html,<h1>x</h1>")), 0);
		check("usuario@ en la autoridad",
				ChatLinks.normalize("https://discord.com@evil.xyz/login"), null);
		check("homografo cirilico", ChatLinks.normalize("https://discоrd.com/"), null);
		check("host sin punto", ChatLinks.normalize("https://localhost/x"), null);

		System.out.println("== no se pisa lo que ya era clicable ==");
		Component already = Component.literal("abrir google.com").withStyle(
				Style.EMPTY.withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/wc")));
		Component keep = ChatLinks.apply(already);
		check("sigue siendo el comando", links(keep), 0);
		check("texto intacto", keep.getString(), "abrir google.com");

		System.out.println("== estilo del link ==");
		Component styled = decorate("mira google.com ahora");
		boolean underlined = false;
		for (Component part : styled.toFlatList()) {
			if (part.getStyle().getClickEvent() != null) {
				underlined = part.getStyle().isUnderlined()
						&& part.getStyle().getColor() != null
						&& ChatLinks.isMarked(part.getStyle());
			}
		}
		check("subrayado, con color y marcado", underlined, true);
		check("la marca guarda la url", ChatLinks.urlOf(
				styled.toFlatList().stream()
						.filter(p -> p.getStyle().getClickEvent() != null)
						.findFirst().orElseThrow().getStyle()),
				"https://google.com");

		System.out.println("== convivencia con el token de imagen ==");
		Component withToken = decorate(
				"https://cdn.discordapp.com/x.png [img:abc.png:100x100]");
		check("la url se linkifica igual", links(withToken), 1);
		check("el token sigue entero en el texto",
				withToken.getString().endsWith("[img:abc.png:100x100]"), true);

		System.out.println(fails == 0 ? "\nTODO OK" : "\n" + fails + " FALLAS");
		System.exit(fails == 0 ? 0 : 1);
	}
}
