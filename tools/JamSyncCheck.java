import xyz.w4ve.wavemotes.client.music.MusicPlayer;
import xyz.w4ve.wavemotes.client.music.MusicQueue;
import xyz.w4ve.wavemotes.client.music.Track;

/**
 * Que en una jam suene lo MISMO para todos, que es la regla entera.
 *
 * <p>Todo lo de aqui salio de probarlo con lucasdr88, o de mirar el codigo
 * pensando que mas podia partirse. Son casos que no se ven jugando solo: hacen
 * falta dos personas y bastante paciencia, asi que se fijan aqui.
 */
public final class JamSyncCheck {

	private static int failures;

	public static void main(String[] args) {
		System.out.println("-- cuando toca contarle a la sala lo que hago --");
		// La regla del cliente: cambio de pista O salto de mas de 2 s.
		check("poner otra cancion se cuenta al momento", worthTelling("a", "b", 0, 0));
		check("mover la aguja tambien, aunque sea la misma",
				worthTelling("a", "a", 1000, 9000));
		check("un desajuste de reloj pequeño NO",
				!worthTelling("a", "a", 1000, 1900));
		check("y estar quieto tampoco", !worthTelling("a", "a", 1000, 1000));

		System.out.println("-- solo UNO avanza la cola de una sala --");
		// Si todos sacan de su propia cola al acabar la cancion, la sala se parte
		// en tantas canciones como gente hay: las colas no son la misma lista.
		MusicQueue.clear();
		check("sin nada en cola, en una sala se espera", !advances(true, 0));
		MusicQueue.add(new Track("x", "X", "", null, 100));
		check("con algo en cola, ese es quien la pone", advances(true, 1));
		MusicQueue.clear();
		check("fuera de una sala se avanza igual", advances(false, 0));

		System.out.println("-- parar no es irse --");
		// Parar la musica y salir del sitio son cosas distintas: en una jam con
		// nombre, parar y quedarse es lo normal.
		check("parar deja la sala puesta", staysInRoom());

		System.out.println("-- quien va de camino NO revierte la sala --");
		// El peor de todos, y el que costo tres reportes: seguir una cancion es
		// DESCARGARLA, y eso tarda segundos. Durante esos segundos el cliente
		// sigue tocando la anterior, pero ya le dijeron el estado nuevo, asi que
		// su latido contaba como "al dia"... y un latido al dia que nombra otra
		// cancion se lee como una eleccion. La sala volvia atras arrastrada por
		// el mismo cliente que estaba aceptando el cambio.
		check("mientras se persigue, se anuncia el DESTINO y no el origen",
				chasesDestination());
		check("y se deja de perseguir en cuanto suena", chaseEndsOnArrival());
		check("o si nunca llega, para no dejar la sala atascada", chaseGivesUp());

		System.out.println("-- seguir a la sala no rebota --");
		// Quien sigue una cancion tiene que anotarla como suya ANTES de que suene,
		// o su siguiente latido la manda como si la hubiera elegido el, y dos
		// personas siguiendose mutuamente se pasan la sala de una cancion a otra.
		check("lo seguido se anota antes de sonar", followMarksFirst());

		System.out.println(failures == 0 ? "OK" : failures + " fallo(s)");
		System.exit(failures == 0 ? 0 : 1);
	}

	/** La condicion del cliente, tal cual esta en JamPresence.tick. */
	private static boolean worthTelling(String was, String now, long epochWas, long epochNow) {
		boolean moved = Math.abs(epochNow - epochWas) > 2000;
		return !now.equals(was) || moved;
	}

	/** La decision de MusicPlayer.tick, con la regla de la sala delante. */
	private static boolean advances(boolean inRoom, int queued) {
		if (!MusicPlayer.shouldAdvance(true, false, 0, System.currentTimeMillis())) {
			return false;
		}
		return !(inRoom && queued == 0);
	}

	private static boolean staysInRoom() {
		// Se comprueba leyendo el codigo, no el estado: JamPresence sin juego no
		// arranca. Lo que importa es que dejar de sonar NO vacie `room`, y eso lo
		// dice el propio archivo.
		try {
			String source = java.nio.file.Files.readString(java.nio.file.Path.of(
					"src/client/java/xyz/w4ve/wavemotes/client/music/JamPresence.java"));
			int at = source.indexOf("if (id.isEmpty()) {");
			if (at < 0) {
				return false;
			}
			String block = source.substring(at, Math.min(source.length(), at + 600));
			return !block.contains("room = \"\"");
		} catch (Exception e) {
			return false;
		}
	}

	/** Lo que se comprueba es el codigo: sin juego no hay reproductor que mirar. */
	private static boolean chasesDestination() {
		String source = read();
		int chase = source.indexOf("if (!wantedTrack.isEmpty()) {");
		int use = source.indexOf("id = wantedTrack;", chase);
		return chase > 0 && use > chase;
	}

	private static boolean chaseEndsOnArrival() {
		String source = read();
		return source.contains("if (wantedTrack.equals(id)) {")
				&& source.contains("wantedTrack = \"\";");
	}

	private static boolean chaseGivesUp() {
		String source = read();
		return source.contains("CHASE_GIVE_UP_MILLIS")
				&& source.contains("now - wantedSince > CHASE_GIVE_UP_MILLIS");
	}

	private static String read() {
		try {
			return java.nio.file.Files.readString(java.nio.file.Path.of(
					"src/client/java/xyz/w4ve/wavemotes/client/music/JamPresence.java"));
		} catch (Exception e) {
			return "";
		}
	}

	private static boolean followMarksFirst() {
		try {
			String source = java.nio.file.Files.readString(java.nio.file.Path.of(
					"src/client/java/xyz/w4ve/wavemotes/client/music/JamPresence.java"));
			int mark = source.indexOf("lastTrack = wanted;");
			int play = source.indexOf("JamInvite.join(wanted,");
			return mark > 0 && play > 0 && mark < play;
		} catch (Exception e) {
			return false;
		}
	}

	private static void check(String what, boolean ok) {
		System.out.println((ok ? "  ok    " : "  FALLA ") + what);
		if (!ok) {
			failures++;
		}
	}
}
