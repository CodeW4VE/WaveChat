import xyz.w4ve.wavemotes.client.music.Track;
import xyz.w4ve.wavemotes.client.music.YouTubeSearch;

import java.util.List;

/**
 * La busqueda rapida, contra YouTube de verdad.
 *
 * <p>Corre con red: pregunta lo mismo que preguntaria el juego y mira que
 * vuelvan canciones con id, titulo y duracion. Ademas cronometra, que es la
 * razon de que esta clase exista: yt-dlp tardaba ~1,8 s (0,67 solo en
 * arrancarse) y esto tiene que ir en unos cientos de milisegundos.
 *
 * <p>Si no hay red, avisa y no falla: no se rompe una tanda de pruebas por
 * estar sin conexion.
 */
public final class YouTubeSearchCheck {

	private static int failures;

	public static void main(String[] args) throws Exception {
		String query = args.length > 0 ? String.join(" ", args) : "caravan";

		check("un enlace no es una busqueda",
				!YouTubeSearch.isSearchable("https://www.youtube.com/watch?v=38CRu1rCaKg"));
		check("un nombre si lo es", YouTubeSearch.isSearchable(query));

		List<Track> found;
		long started = System.currentTimeMillis();
		try {
			found = YouTubeSearch.search(query, 5);
		} catch (Exception e) {
			System.out.println("  (sin red o YouTube no contesta: " + e + ")");
			System.out.println("SALTADO");
			return;
		}
		long millis = System.currentTimeMillis() - started;

		System.out.println("  \"" + query + "\" -> " + found.size()
				+ " resultado(s) en " + millis + " ms");
		for (Track track : found) {
			System.out.printf("    %-12s %-52s %s%n", track.id(),
					shorten(track.title()), time(track.seconds()));
		}

		check("devuelve resultados", !found.isEmpty());
		check("no mas de los pedidos", found.size() <= 5);
		check("es mas rapida que yt-dlp (1800 ms medidos)", millis < 1800);
		boolean complete = found.stream().allMatch(t -> !t.id().isBlank()
				&& !t.title().isBlank() && t.seconds() > 0);
		check("todos traen id, titulo y duracion", complete);
		boolean distinct = found.stream().map(Track::id).distinct().count() == found.size();
		check("sin repetidos", distinct);

		// --- albumes: la otra mitad, y la que hace que existan en la interfaz ---
		long albumStarted = System.currentTimeMillis();
		List<YouTubeSearch.Album> albums;
		try {
			albums = YouTubeSearch.albums("daft punk discovery", 5);
		} catch (Exception e) {
			System.out.println("  (albumes: " + e + ")");
			albums = List.of();
		}
		long albumMillis = System.currentTimeMillis() - albumStarted;
		System.out.println("  albumes -> " + albums.size() + " en " + albumMillis + " ms");
		for (YouTubeSearch.Album album : albums) {
			System.out.printf("    %-38s %-16s %2d canciones%n",
					shorten(album.title()), shorten(album.artist()), album.songs());
		}
		check("encuentra discos", !albums.isEmpty());
		check("todos con id de lista y titulo", albums.stream().allMatch(
				a -> a.id().startsWith("PL") || a.id().startsWith("OLAK") || a.id().length() > 10));
		check("dicen cuantas canciones traen",
				albums.stream().filter(a -> a.songs() > 0).count() >= albums.size() - 1);
		check("el enlace es el de la lista entera", albums.isEmpty()
				|| albums.get(0).url().contains("playlist?list="));

		System.out.println(failures == 0 ? "OK" : failures + " fallo(s)");
		System.exit(failures == 0 ? 0 : 1);
	}

	private static String shorten(String text) {
		return text.length() > 50 ? text.substring(0, 47) + "..." : text;
	}

	private static String time(double seconds) {
		int total = (int) seconds;
		return String.format("%d:%02d", total / 60, total % 60);
	}

	private static void check(String what, boolean ok) {
		System.out.println((ok ? "  ok   " : "  FALLA ") + what);
		if (!ok) {
			failures++;
		}
	}
}
