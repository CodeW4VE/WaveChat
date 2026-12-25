import xyz.w4ve.wavemotes.client.music.MusicPlayer;
import xyz.w4ve.wavemotes.client.music.MusicQueue;
import xyz.w4ve.wavemotes.client.music.Track;

import java.util.List;

/**
 * Que un album no se vacie solo, ni salga desordenado.
 *
 * <p>Esto existe por un fallo que se comio las tres cosas de golpe: la bandera
 * de "estoy buscando la siguiente" se bajaba en el mismo tick en que se subia,
 * y como traer una cancion es asincrono, el tick siguiente (una veinteava de
 * segundo despues) veia la MISMA pista terminada y sacaba otra cancion, y otra.
 * Un disco de catorce se quedaba sin cola en menos de un segundo y catorce
 * descargas competian entre si: sonaba la que ganase, de ahi el orden aleatorio.
 *
 * <p>No hace falta tarjeta de sonido: lo que se prueba es la decision.
 */
public final class QueueAdvanceCheck {

	private static int failures;

	public static void main(String[] args) {
		long now = System.currentTimeMillis();

		System.out.println("-- cuando toca pasar a la siguiente --");
		check("una pista a medias no pasa de largo",
				!MusicPlayer.shouldAdvance(false, false, 0, now));
		check("una pista terminada arranca la siguiente",
				MusicPlayer.shouldAdvance(true, false, 0, now));
		check("mientras se esta trayendo una, NO se saca otra",
				!MusicPlayer.shouldAdvance(true, true, now - 3000, now));
		check("y sigue sin sacarse por muchos ticks que pasen",
				!MusicPlayer.shouldAdvance(true, true, now - 20_000, now));
		check("pero si algo se quedo colgado, la cola no se queda muda para siempre",
				MusicPlayer.shouldAdvance(true, true,
						now - MusicPlayer.ADVANCE_TIMEOUT_MILLIS - 1000, now));

		System.out.println("-- el fallo original, contado en ticks --");
		// Veinte ticks por segundo con la pista terminada mientras se descarga la
		// siguiente. Antes: veinte canciones sacadas. Ahora: una.
		MusicQueue.clear();
		for (int i = 1; i <= 14; i++) {
			MusicQueue.add(new Track("id" + i, "Cancion " + i, "Disco", null, 200));
		}
		boolean advancing = false;
		long since = 0;
		int taken = 0;
		for (int tick = 0; tick < 20; tick++) {
			if (MusicPlayer.shouldAdvance(true, advancing, since, now + tick * 50L)) {
				advancing = true;
				since = now + tick * 50L;
				MusicQueue.poll();
				taken++;
			}
		}
		System.out.println("     canciones sacadas en un segundo de ticks: " + taken);
		check("solo se saca UNA cancion por cancion terminada", taken == 1, taken);
		check("el disco sigue entero en la cola", MusicQueue.size() == 13, MusicQueue.size());

		List<Track> left = MusicQueue.upcoming();
		check("y en su orden", left.get(0).title().equals("Cancion 2")
				&& left.get(left.size() - 1).title().equals("Cancion 14"));
		MusicQueue.clear();

		System.out.println("-- una pista solo pasa el turno UNA vez --");
		// La bandera sola no basta: cualquiera puede bajarla (poner otra cancion
		// mientras una terminada sigue en pantalla), y entonces la misma pista
		// muerta saca cancion tras cancion. Atarlo a la pista es lo que no se
		// puede correr.
		MusicQueue.clear();
		for (int i = 1; i <= 5; i++) {
			MusicQueue.add(new Track("q" + i, "Q" + i, "", null, 100));
		}
		Object dead = new Object();
		Object handedOver = null;
		int pulled = 0;
		for (int tick = 0; tick < 40; tick++) {
			// La bandera se baja a cada rato, como pasa de verdad.
			boolean busy = tick % 3 == 0;
			if (dead != handedOver && MusicPlayer.shouldAdvance(true, busy, 0, now)) {
				handedOver = dead;
				MusicQueue.poll();
				pulled++;
			}
		}
		System.out.println("     canciones sacadas por una pista muerta: " + pulled);
		check("solo saca una, pase lo que pase con la bandera", pulled == 1, pulled);
		check("el resto del disco sigue en la cola", MusicQueue.size() == 4,
				MusicQueue.size());
		MusicQueue.clear();

		System.out.println("-- mover canciones de sitio --");
		MusicQueue.clear();
		for (String name : new String[]{"A", "B", "C"}) {
			MusicQueue.add(new Track("id" + name, name, "", null, 100));
		}
		check("bajar una la pone despues de la siguiente", MusicQueue.move(0, 1) == 1
				&& titles().equals(List.of("B", "A", "C")), titles());
		check("subirla la devuelve a su sitio", MusicQueue.move(1, -1) == 0
				&& titles().equals(List.of("A", "B", "C")), titles());
		check("la primera no sube mas", MusicQueue.move(0, -1) == 0
				&& titles().equals(List.of("A", "B", "C")), titles());
		check("ni la ultima baja mas", MusicQueue.move(2, 1) == 2
				&& titles().equals(List.of("A", "B", "C")), titles());
		check("y una fila que ya no existe no borra nada",
				MusicQueue.move(9, -1) >= 0 && MusicQueue.size() == 3, MusicQueue.size());
		MusicQueue.clear();

		System.out.println(failures == 0 ? "OK" : failures + " fallo(s)");
		System.exit(failures == 0 ? 0 : 1);
	}

	private static List<String> titles() {
		return MusicQueue.upcoming().stream().map(Track::title).toList();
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
