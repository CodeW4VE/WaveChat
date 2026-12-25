import xyz.w4ve.wavemotes.client.music.MusicBrainz;
import xyz.w4ve.wavemotes.client.music.Track;
import xyz.w4ve.wavemotes.client.music.YouTubeSearch;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

/**
 * Buscar discos donde el artista es el artista.
 *
 * <p>Existe por una queja concreta: buscando "in rainbows" en YouTube salian
 * ExoArchive, Mica Medusa y Matthew LeFebvre, que son quienes montaron esas
 * listas. Lo que se comprueba aqui es lo unico que importaba: que buscando
 * "in rainbows" salga **Radiohead**.
 */
public final class MusicBrainzCheck {

	private static int failures;

	public static void main(String[] args) throws Exception {
		String query = args.length > 0 ? String.join(" ", args) : "in rainbows";

		List<YouTubeSearch.Album> albums;
		long started = System.currentTimeMillis();
		try {
			albums = MusicBrainz.albums(query, 5);
		} catch (Exception e) {
			System.out.println("  (sin red o MusicBrainz no contesta: " + e + ")");
			System.out.println("SALTADO");
			return;
		}
		System.out.println("-- \"" + query + "\" en " + (System.currentTimeMillis() - started) + " ms --");
		for (YouTubeSearch.Album album : albums) {
			System.out.printf("   %-34s %s%n", cut(album.title(), 33), album.artist());
		}
		check("encuentra discos", !albums.isEmpty());
		check("el primero es el que se buscaba",
				albums.get(0).title().toLowerCase().contains("in rainbows"),
				albums.get(0).title());
		check("y el artista es el ARTISTA, no quien hizo una lista",
				albums.get(0).artist().toLowerCase().contains("radiohead"),
				albums.get(0).artist());
		check("trae el año, que es lo que separa un disco de su remaster",
				albums.get(0).artist().matches(".*\\d{4}.*"), albums.get(0).artist());

		System.out.println("-- el disco por dentro --");
		List<Track> tracks = MusicBrainz.tracks(albums.get(0).id(), 50);
		for (int i = 0; i < Math.min(4, tracks.size()); i++) {
			System.out.printf("   %2d. %-30s %s%n", i + 1, cut(tracks.get(i).title(), 29),
					(int) tracks.get(i).seconds() + "s");
		}
		check("trae sus canciones", tracks.size() >= 8, tracks.size());
		check("en su orden", !tracks.isEmpty()
				&& tracks.get(0).title().toLowerCase().contains("15 step"),
				tracks.isEmpty() ? "-" : tracks.get(0).title());
		check("con duraciones de verdad",
				tracks.stream().allMatch(t -> t.seconds() > 30));
		check("todas del mismo artista", tracks.stream().allMatch(
				t -> t.artist().toLowerCase().contains("radiohead")));
		check("y sin id, porque hay que ir a buscarlas donde suenen",
				tracks.stream().allMatch(t -> t.id().isEmpty()));

		System.out.println("-- la caratula --");
		String cover = MusicBrainz.cover(albums.get(0).id());
		check("hay una direccion para la portada", cover != null && cover.startsWith("https"));
		HttpResponse<Void> art = HttpClient.newBuilder()
				.followRedirects(HttpClient.Redirect.NORMAL).build().send(
						HttpRequest.newBuilder(URI.create(cover))
								.header("User-Agent", "WaveChat/1.0").build(),
						HttpResponse.BodyHandlers.discarding());
		System.out.println("   " + art.statusCode() + " para " + albums.get(0).title());
		check("y existe de verdad", art.statusCode() == 200, art.statusCode());
		check("un id de YouTube NO se confunde con uno de aqui",
				MusicBrainz.cover("PLSdoVPM5WnndLX6Ngmb8wktMF61dJirKl") == null);

		System.out.println(failures == 0 ? "OK" : failures + " fallo(s)");
		System.exit(failures == 0 ? 0 : 1);
	}

	private static String cut(String text, int width) {
		return text.length() > width ? text.substring(0, width - 1) + "…" : text;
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
