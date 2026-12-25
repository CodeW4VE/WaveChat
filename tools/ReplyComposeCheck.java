import xyz.w4ve.wavemotes.client.reply.ChatReply;
import xyz.w4ve.wavemotes.client.update.VersionCheck;

/**
 * What cannot be seen at a glance about the new reply:
 * - that prefix plus message NEVER goes over the 256 of chat,
 * - that what gets trimmed is the quote and not what the player wrote,
 * - that the format that travels is still the one {@code decorate} understands,
 * - that "3.10.0" is greater than "3.4.1" (comparing as text would say otherwise).
 */
public final class ReplyComposeCheck {
	private static int fails;

	public static void main(String[] args) {
		String longBody = "x".repeat(250);
		String longQuote = "y".repeat(400);

		String composed = ChatReply.compose("Hugo", longQuote, longBody);
		check("cabe en 256", composed.length() <= ChatReply.MAX_MESSAGE,
				"largo " + composed.length());
		check("no se come el mensaje", composed.endsWith("x".repeat(50)),
				"el final del mensaje se perdio: " + composed);

		String normal = ChatReply.compose("Hugo", "mira esto que encontre", "ola");
		check("formato de transporte", normal.equals("↪ Hugo: mira esto que encontre | ola"),
				normal);
		check("lo reconoce el render", ChatReply.has("<TVTvirus> " + normal), normal);
		check("responde a Hugo", ChatReply.repliesTo("<TVTvirus> " + normal, "Hugo"), normal);

		String nested = ChatReply.compose("TVTvirus", normal, "y yo que se");
		check("no encadena citas", nested.indexOf('|') == nested.lastIndexOf('|'), nested);

		check("sin autor no toca nada",
				ChatReply.compose(null, "algo", "hola").equals("hola"), "");

		int budget = ChatReply.budgetFor("Hugo", "mira esto que encontre");
		check("el presupuesto deja sitio al prefijo",
				budget + "↪ Hugo: mira esto que encontre | ".length() <= ChatReply.MAX_MESSAGE,
				"budget " + budget);

		check("3.10.0 > 3.4.1", VersionCheck.compare("3.10.0", "3.4.1") > 0, "");
		check("3.4.1 = 3.4.1", VersionCheck.compare("3.4.1", "3.4.1") == 0, "");
		check("3.4.1+1.21 = 3.4.1", VersionCheck.compare("3.4.1+1.21", "3.4.1") == 0, "");
		check("3.4.1 < 3.5", VersionCheck.compare("3.4.1", "3.5") < 0, "");
		check("basura no explota", VersionCheck.compare("", "3.4.1") < 0, "");

		System.out.println(fails == 0 ? "OK" : fails + " fallos");
		System.exit(fails == 0 ? 0 : 1);
	}

	private static void check(String name, boolean ok, String detail) {
		System.out.println((ok ? "  ok   " : "  FALLA ") + name + (ok ? "" : "  -> " + detail));
		if (!ok) {
			fails++;
		}
	}
}
