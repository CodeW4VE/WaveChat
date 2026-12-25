import xyz.w4ve.wavemotes.client.music.LocalFetch;
import xyz.w4ve.wavemotes.client.music.Track;

/**
 * Fetching a song on this machine, which is what gets past YouTube turning the
 * server away.
 *
 * <p>It runs the real tools, so it needs network and yt-dlp. On a machine with
 * neither it does not fail: it reports that this computer can only listen to
 * what somebody else added, which is exactly how the mod behaves there.
 */
public class LocalFetchCheck {
	static int fails = 0;

	static void check(String what, Object got, Object expected) {
		boolean ok = String.valueOf(got).equals(String.valueOf(expected));
		if (!ok) fails++;
		System.out.println((ok ? "  OK    " : "  FALLA ") + what + ": " + got
				+ (ok ? "" : " (esperaba " + expected + ")"));
	}

	public static void main(String[] args) throws Exception {
		System.out.println("yt-dlp: " + LocalFetch.ytdlpPath());
		if (!LocalFetch.available()) {
			System.out.println("Esta maquina no puede traer canciones nuevas; solo escuchar\n"
					+ "las que otro haya anadido. Nada que comprobar aqui.");
			return;
		}

		System.out.println("\n-- buscar por nombre --");
		Track found = LocalFetch.search(args.length > 0 ? args[0] : "hank levy whiplash");
		check("encuentra algo", found != null, true);
		if (found == null) {
			System.exit(1);
		}
		System.out.println("  ..     " + found.title() + " | " + found.artist()
				+ " | " + Math.round(found.seconds()) + " s | id " + found.id());
		check("trae id", !found.id().isEmpty(), true);
		check("trae duracion", found.seconds() > 0, true);

		System.out.println("\n-- buscar un enlace directo --");
		Track byUrl = LocalFetch.search("https://www.youtube.com/watch?v=-jAtHf9RA4w");
		check("el enlace da el id esperado", byUrl == null ? null : byUrl.id(), "-jAtHf9RA4w");

		System.out.println("\n-- algo que no existe --");
		Track nothing = LocalFetch.search("zzzqqq no existe esta cancion 91823741");
		System.out.println("  ..     devolvio: " + (nothing == null ? "null" : nothing.title()));

		System.out.println("\n-- varias opciones, como un bot de musica --");
		var many = LocalFetch.searchMany(args.length > 0 ? args[0] : "whiplash", 5);
		check("devuelve varias", many.size() > 1, true);
		for (Track option : many) {
			System.out.println("  ..     " + option.title() + "  ("
					+ Math.round(option.seconds()) + " s)");
		}
		check("ninguna sin id", many.stream().allMatch(t -> !t.id().isEmpty()), true);
		check("un enlace no abre lista",
				LocalFetch.searchMany("https://www.youtube.com/watch?v=-jAtHf9RA4w", 5).size(), 1);

		System.out.println("\n-- reconocer un album --");
		check("una lista de YouTube",
				LocalFetch.isAlbum("https://www.youtube.com/playlist?list=PL4QZuO1nhH5H"), true);
		check("un video dentro de una lista",
				LocalFetch.isAlbum("https://www.youtube.com/watch?v=abc&list=PL4QZ"), true);
		check("un video suelto NO", LocalFetch.isAlbum("https://youtu.be/-jAtHf9RA4w"), false);
		check("un nombre escrito NO", LocalFetch.isAlbum("hank levy whiplash"), false);

		System.out.println("\n-- traer un album entero --");
		var album = LocalFetch.album(
				"https://www.youtube.com/playlist?list=PL4QZuO1nhH5HPzyFuPRPj5KM0-58Etqag", 50);
		check("trae varias canciones", album.size() > 1, true);
		System.out.println("  ..     " + album.size() + " canciones, primera: "
				+ (album.isEmpty() ? "-" : album.get(0).title()));
		check("todas con id", album.stream().allMatch(t -> !t.id().isEmpty()), true);

		System.out.println(fails == 0 ? "\nTODO OK" : "\n" + fails + " FALLAN");
		if (fails > 0) System.exit(1);
	}
}
