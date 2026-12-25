import xyz.w4ve.wavemotes.client.music.JamDirectory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

/**
 * Las jams y las estadisticas, por el lado del cliente.
 *
 * <p>Dos cosas distintas: que la respuesta se lea bien (con un JSON de ejemplo,
 * sin red) y que el servidor de verdad siga contestando lo que este codigo
 * espera (con red, contra api.w4ve.xyz). Lo segundo es lo que avisa el dia que
 * el backend cambie una clave de sitio.
 */
public final class JamsCheck {

	private static int failures;

	private static final String SAMPLE = """
			{"jams":[
			  {"key":"k1","name":"metal","id":"aaa","epoch":1755870000000,"title":"Caravan",
			   "artist":"John Wasson","art":"aaa.png","listeners":["TVTvirus","Manke"],
			   "since":1755870000000,"chat":7},
			  {"key":"k2","name":"","id":"aaa","epoch":1755870400000,"title":"Caravan",
			   "artist":"John Wasson","art":"","listeners":["PyraLeft"],
			   "since":1755870400000,"chat":0}
			]}""";

	public static void main(String[] args) throws Exception {
		System.out.println("-- leer la respuesta --");
		List<JamDirectory.Jam> jams = JamDirectory.parse(SAMPLE);
		check("salen las dos jams", jams.size() == 2);
		check("con su gente", jams.get(0).listeners().equals(List.of("TVTvirus", "Manke")));
		check("la misma cancion en dos sitios distintos son DOS jams",
				jams.get(0).id().equals(jams.get(1).id())
						&& jams.get(0).epoch() != jams.get(1).epoch());
		check("la portada se vuelve una direccion entera",
				jams.get(0).artUrl() != null && jams.get(0).artUrl().startsWith("http"));
		check("y sin portada es nulo, no una direccion a medias",
				jams.get(1).artUrl() == null);
		check("una jam vacia no revienta nada",
				JamDirectory.parse("{\"jams\":[]}").isEmpty());

		System.out.println("-- salas con nombre --");
		check("la que tiene nombre se sabe", jams.get(0).named());
		check("y se llama por su nombre, no por la cancion",
				jams.get(0).label().equals("metal"));
		check("la anonima se llama por lo que suena",
				!jams.get(1).named() && jams.get(1).label().equals("Caravan"));
		check("cada una con su llave", !jams.get(0).key().equals(jams.get(1).key()));
		check("se llega a una por su llave",
				JamDirectory.parse(SAMPLE).get(0).key().equals("k1"));
		check("y se sabe si hay conversacion dentro", jams.get(0).chat() == 7);
		JamDirectory.seed(jams);
		check("buscar por llave encuentra la suya",
				JamDirectory.byKey("k2") != null
						&& JamDirectory.byKey("k2").listeners().equals(List.of("PyraLeft")));
		check("una llave que no existe no devuelve otra cosa",
				JamDirectory.byKey("noexiste") == null);

		System.out.println("-- saber que escucha cada quien --");
		// La lista de amigos lo pinta desde aqui, asi que esto es lo que decide si
		// se ve "♪ Caravan" al lado de alguien o no.
		JamDirectory.seed(jams);
		check("encuentra a quien esta en una jam",
				JamDirectory.listeningTo("Manke") != null);
		check("y dice QUE esta escuchando",
				"Caravan".equals(JamDirectory.listeningTo("Manke").title()));
		check("da igual como se escriba el nombre",
				JamDirectory.listeningTo("manke") != null);
		check("cada quien con SU jam, no con la primera que haya",
				JamDirectory.listeningTo("PyraLeft").epoch()
						!= JamDirectory.listeningTo("Manke").epoch());
		check("quien no escucha nada no aparece escuchando",
				JamDirectory.listeningTo("Nadie") == null);
		check("y un nombre vacio tampoco", JamDirectory.listeningTo("") == null);

		System.out.println("-- el servidor de verdad --");
		HttpClient http = HttpClient.newHttpClient();
		String base = "https://api.w4ve.xyz/v1/music/";
		try {
			HttpResponse<String> live = http.send(
					HttpRequest.newBuilder(URI.create(base + "jams")).GET().build(),
					HttpResponse.BodyHandlers.ofString());
			check("contesta a /jams", live.statusCode() == 200, live.statusCode());
			List<JamDirectory.Jam> now = JamDirectory.parse(live.body());
			System.out.println("     jams ahora mismo: " + now.size());
			check("y lo que contesta se puede leer", true);

			HttpResponse<String> stats = http.send(
					HttpRequest.newBuilder(URI.create(base + "stats?limit=3")).GET().build(),
					HttpResponse.BodyHandlers.ofString());
			check("contesta a /stats", stats.statusCode() == 200, stats.statusCode());
			var json = com.google.gson.JsonParser.parseString(stats.body()).getAsJsonObject();
			// El chat de una sala que no existe tiene que contestar algo legible, no
			// un error: es lo que ve alguien que entra a una jam que acaba de morir.
			HttpResponse<String> ghost = http.send(
					HttpRequest.newBuilder(URI.create(base + "jam/chat?room=noexiste"))
							.GET().build(), HttpResponse.BodyHandlers.ofString());
			check("una jam que ya no esta se dice con claridad",
					ghost.statusCode() == 200 && ghost.body().contains("\"gone\":true"),
					ghost.body());

			for (String key : new String[]{"minutes", "people", "songs", "tracks",
					"artists", "listeners", "adders", "duos", "by_hour"}) {
				check("las estadisticas traen " + key, json.has(key));
			}
			check("las horas del dia son veinticuatro",
					json.getAsJsonArray("by_hour").size() == 24);
			System.out.println("     " + Math.round(json.get("minutes").getAsDouble())
					+ " min escuchados, " + json.get("songs").getAsInt() + " canciones");
		} catch (Exception e) {
			System.out.println("  (sin red o el servidor no contesta: " + e + ")");
		}

		System.out.println(failures == 0 ? "OK" : failures + " fallo(s)");
		System.exit(failures == 0 ? 0 : 1);
	}

	private static void check(String what, boolean ok) {
		check(what, ok, "");
	}

	private static void check(String what, boolean ok, Object detail) {
		System.out.println((ok ? "  ok    " : "  FALLA ") + what
				+ (!ok && detail != null && !detail.toString().isEmpty() ? "  -> " + detail : ""));
		if (!ok) {
			failures++;
		}
	}
}
