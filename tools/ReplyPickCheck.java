import xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer;
import xyz.w4ve.wavemotes.client.reply.ReplyTarget;

/**
 * Shift + Up/Down over the chat: where each press lands, and how far the chat
 * scrolls so the picked message can be seen. The edges are what matter: the
 * oldest must not wrap round to the newest, and Down past the newest must let go.
 */
public class ReplyPickCheck {
	static int fails = 0;
	static void check(String what, Object got, Object expected) {
		boolean ok = String.valueOf(got).equals(String.valueOf(expected));
		if (!ok) fails++;
		System.out.println((ok ? "  OK    " : "  FALLA ") + what + ": " + got
				+ (ok ? "" : " (esperaba " + expected + ")"));
	}

	public static void main(String[] args) {
		System.out.println("Shift + flechas");
		check("primer Shift+Up = el mas nuevo", ReplyTarget.step(-1, 5, true), 0);
		check("otro Shift+Up = el anterior", ReplyTarget.step(0, 5, true), 1);
		check("en el mas viejo se queda (no da la vuelta)", ReplyTarget.step(4, 5, true), 4);
		check("Shift+Down vuelve al mas nuevo", ReplyTarget.step(1, 5, false), 0);
		check("Shift+Down pasado el mas nuevo suelta", ReplyTarget.step(0, 5, false), -1);
		check("Shift+Down sin nada elegido no hace nada", ReplyTarget.step(-1, 5, false), -1);
		check("sin mensajes no elige nada", ReplyTarget.step(-1, 0, true), -1);
		check("si el elegido desaparecio, empieza por el mas nuevo", ReplyTarget.step(7, 3, true), 0);

		System.out.println("scroll para que se vea (filas desde abajo, 10 por pagina)");
		check("ya visible: no se mueve", MinecraftChatRenderer.scrollToShow(0, 10, 2, 3, 50), 0);
		check("mas arriba de la pagina: sube lo justo", MinecraftChatRenderer.scrollToShow(0, 10, 14, 15, 50), 6);
		check("por debajo (scrolleado arriba): baja hasta el", MinecraftChatRenderer.scrollToShow(20, 10, 4, 5, 50), 4);
		check("mas alto que la pagina: se ve su final", MinecraftChatRenderer.scrollToShow(0, 10, 30, 45, 50), 30);
		check("nunca pasa del tope", MinecraftChatRenderer.scrollToShow(0, 10, 48, 49, 50), 40);
		check("chat mas corto que la pagina", MinecraftChatRenderer.scrollToShow(0, 10, 3, 3, 5), 0);

		System.out.println(fails == 0 ? "\nTODO OK" : "\n" + fails + " FALLARON");
		System.exit(fails == 0 ? 0 : 1);
	}
}
