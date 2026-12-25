import xyz.w4ve.wavemotes.client.WaveOops;
import xyz.w4ve.wavemotes.client.music.MusicService;

import java.io.IOException;

/**
 * Que un fallo normal se diga y un BUG se denuncie.
 *
 * <p>La linea entre los dos es lo unico que importa aqui. Si un "nadie ha
 * traido esa cancion" pidiera reportar, la gente reportaria el uso normal y
 * dejaria de leer los avisos; si un fallo de verdad se disfrazara de mensaje
 * normal, nadie se enteraria nunca. Y el codigo tiene que ser **el mismo** para
 * dos personas con el mismo fallo, que es lo que lo hace servir de algo.
 */
public final class OopsCheck {

	private static int failures;

	public static void main(String[] args) {
		System.out.println("-- lo normal se dice y ya --");
		check("no estar en el servidor todavia",
				WaveOops.expected(new MusicService.NotOnServer("HTTP 404")));
		check("YouTube que no habla con este PC",
				WaveOops.expected(new IOException(
						"YouTube is not answering this computer right now; ask whoever "
						+ "is playing it to add it")));
		check("un video que no esta disponible",
				WaveOops.expected(new IOException("that video is not available")));
		check("no encontrar la cancion",
				WaveOops.expected(new IOException("I could not find that one")));
		check("no tener yt-dlp",
				WaveOops.expected(new IOException(
						"yt-dlp is not installed on this computer")));

		System.out.println("-- un bug se denuncia --");
		check("un fallo de programa NO es normal",
				!WaveOops.expected(new NullPointerException()));
		check("un 500 del servidor tampoco",
				!WaveOops.expected(new IllegalStateException("HTTP 500")));
		check("ni algo sin mensaje", !WaveOops.expected(new RuntimeException()));

		System.out.println("-- el codigo sirve para algo --");
		// El mensaje entero necesita un juego arrancado (lleva hover), asi que se
		// comprueba el codigo, que es la parte que tiene que ser fiable.
		String one = WaveOops.code("JOIN", new NullPointerException("a"));
		String two = WaveOops.code("JOIN", new NullPointerException("b"));
		check("dos personas con el mismo fallo dan el MISMO codigo",
				one.equals(two), one + " vs " + two);
		String other = WaveOops.code("PLAY", new NullPointerException("a"));
		check("y otro sitio da otro codigo", !one.equals(other), one + " vs " + other);
		String kind = WaveOops.code("JOIN", new IllegalStateException("a"));
		check("otra clase de fallo, otro codigo", !one.equals(kind), one + " vs " + kind);
		check("el codigo lleva el sitio delante", one.startsWith("JOIN-"), one);
		check("y cuatro caracteres detras", one.length() == "JOIN-".length() + 4, one);
		check("solo mayusculas y numeros, para leerlo de una captura",
				one.matches("[A-Z0-9]+-[0-9A-F]{4}"), one);
		System.out.println("     ejemplo: " + one + "  ·  " + other + "  ·  " + kind);

		System.out.println(failures == 0 ? "OK" : failures + " fallo(s)");
		System.exit(failures == 0 ? 0 : 1);
	}

	/** Saca el codigo del mensaje, que es como llegaria desde una captura. */
	private static String code(String message) {
		for (String word : message.split("[\\s()]+")) {
			if (word.matches("[A-Z0-9]+-[0-9A-F]{4}")) {
				return word;
			}
		}
		return "(sin codigo)";
	}

	private static void check(String what, boolean ok) {
		check(what, ok, "");
	}

	private static void check(String what, boolean ok, Object detail) {
		System.out.println((ok ? "  ok    " : "  FALLA ") + what
				+ (!ok && !detail.toString().isEmpty() ? "  -> " + detail : ""));
		if (!ok) {
			failures++;
		}
	}
}
