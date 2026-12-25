import xyz.w4ve.wavemotes.client.music.SpotifyLinks;
import xyz.w4ve.wavemotes.client.music.Track;
import xyz.w4ve.wavemotes.client.music.YouTubeSearch;

import java.util.List;

/**
 * Enlaces de Spotify: leerlos aqui y sonarlos desde otro sitio.
 *
 * <p>Corre contra Spotify de verdad. Lo que se comprueba no es solo que se lean:
 * es que **de un album salgan sus canciones en orden y con el nombre bien**, que
 * es la razon entera de pegar un enlace de Spotify en vez de escribir el nombre.
 * Y que con ese nombre se encuentre algo que si se pueda reproducir.
 */
public final class SpotifyCheck {

	private static int failures;

	private static final String TRACK =
			"https://open.spotify.com/track/5CQ30WqJwcep0pYcV4AMNc";
	private static final String ALBUM =
			"https://open.spotify.com/album/2guirTSEqLizK7j9i1MTTZ";

	public static void main(String[] args) throws Exception {
		System.out.println("-- reconocer enlaces --");
		check("una cancion de Spotify", SpotifyLinks.is(TRACK));
		check("un album tambien", SpotifyLinks.is(ALBUM));
		check("y se distingue el album de la cancion",
				SpotifyLinks.isAlbum(ALBUM) && !SpotifyLinks.isAlbum(TRACK));
		check("un enlace con idioma dentro vale igual",
				SpotifyLinks.is("https://open.spotify.com/intl-es/track/5CQ30WqJwcep0pYcV4AMNc"));
		check("un enlace de YouTube NO es de Spotify",
				!SpotifyLinks.is("https://www.youtube.com/watch?v=38CRu1rCaKg"));
		check("ni un nombre escrito", !SpotifyLinks.is("caravan"));

		System.out.println("-- leer una cancion --");
		SpotifyLinks.Release one;
		try {
			one = SpotifyLinks.read(TRACK);
		} catch (Exception e) {
			System.out.println("  (sin red o Spotify no contesta: " + e + ")");
			System.out.println("SALTADO");
			return;
		}
		check("se lee", one != null && !one.tracks().isEmpty());
		Track song = one.tracks().get(0);
		System.out.println("     " + song.title() + " | " + song.artist()
				+ " | " + (int) song.seconds() + " s");
		check("con su titulo", song.title().toLowerCase().contains("stairway"));
		check("con su artista", song.artist().toLowerCase().contains("led zeppelin"));
		check("y con su duracion", song.seconds() > 60);
		check("sin id, porque un id de Spotify no sirve para sonar",
				song.id().isEmpty());

		System.out.println("-- leer un album entero --");
		SpotifyLinks.Release record = SpotifyLinks.read(ALBUM);
		System.out.println("     " + record.title() + ": " + record.tracks().size()
				+ " canciones");
		check("trae varias canciones", record.tracks().size() > 5);
		check("no es una cancion suelta", !record.single());
		check("todas con nombre y artista", record.tracks().stream().allMatch(
				t -> !t.title().isBlank() && !t.artist().isBlank()));
		// El orden es la mitad del motivo de pegar un album: si no, daria igual
		// buscar las canciones a mano.
		check("en el orden del disco",
				record.tracks().get(0).title().toLowerCase().contains("teen spirit"),
				record.tracks().get(0).title());

		System.out.println("-- y con ese nombre se encuentra algo que suene --");
		String query = SpotifyLinks.query(record.tracks().get(0));
		System.out.println("     buscando: " + query);
		List<Track> found = YouTubeSearch.search(query, 1);
		check("hay donde sonarla", !found.isEmpty());
		if (!found.isEmpty()) {
			System.out.println("     -> " + found.get(0).title()
					+ "  [" + found.get(0).id() + "]");
			check("y eso ya trae id", !found.get(0).id().isEmpty());
		}

		System.out.println(failures == 0 ? "OK" : failures + " fallo(s)");
		System.exit(failures == 0 ? 0 : 1);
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
