import xyz.w4ve.wavemotes.client.WaveHttp;

import java.net.URI;
import java.net.http.HttpRequest;
import java.time.Duration;

/**
 * The second name the mod can ask for when the first one is blocked.
 *
 * <p>The kades case (2026-08-17): his network answers everything addressed to
 * `api.w4ve.xyz` with a block page, so no HTTP version and no timeout gets the
 * image through. The way out is asking the mirror on `workers.dev` for the same
 * thing, and what has to be right is the rewrite: same path, same query, same
 * method, same body, and a host of ours turned into its prefix in the mirror.
 *
 * <p>What is NOT allowed is rewriting a host that is not ours: that would be the
 * mod sending somebody else's request through our Worker.
 */
public final class MirrorCheck {
	private static int failures = 0;

	private static void expect(String what, boolean ok) {
		System.out.println((ok ? "  OK   " : "  FALLA") + " " + what);
		if (!ok) {
			failures++;
		}
	}

	public static void main(String[] args) throws Exception {
		System.out.println("== reescritura al espejo ==");
		HttpRequest media = HttpRequest.newBuilder(
				URI.create("https://api.w4ve.xyz/v1/media/57241e4bea94d8ca.jpg"))
				.timeout(Duration.ofSeconds(30))
				.header("User-Agent", "WaveChat/3.8.4")
				.GET().build();
		HttpRequest mirrored = WaveHttp.throughMirror(media);
		expect("api.w4ve.xyz sale por /api del espejo",
				"https://wavechat-mirror.w4ve.workers.dev/api/v1/media/57241e4bea94d8ca.jpg"
						.equals(mirrored.uri().toString()));
		expect("el metodo se mantiene", "GET".equals(mirrored.method()));
		expect("las cabeceras propias viajan",
				mirrored.headers().firstValue("User-Agent").orElse("").startsWith("WaveChat/"));
		expect("el timeout se mantiene", mirrored.timeout().isPresent());

		HttpRequest update = HttpRequest.newBuilder(
				URI.create("https://mine.w4ve.xyz/dl/wavechat-latest.json?v=3")).GET().build();
		expect("mine.w4ve.xyz sale por /mine, con la query intacta",
				"https://wavechat-mirror.w4ve.workers.dev/mine/dl/wavechat-latest.json?v=3"
						.equals(WaveHttp.throughMirror(update).uri().toString()));

		HttpRequest upload = HttpRequest.newBuilder(URI.create("https://api.w4ve.xyz/v1/upload"))
				.header("Content-Type", "image/png")
				.POST(HttpRequest.BodyPublishers.ofByteArray(new byte[] {1, 2, 3, 4})).build();
		HttpRequest mirroredUpload = WaveHttp.throughMirror(upload);
		expect("un POST sigue siendo POST", "POST".equals(mirroredUpload.method()));
		expect("y se lleva su cuerpo entero",
				mirroredUpload.bodyPublisher().map(b -> b.contentLength() == 4).orElse(false));

		System.out.println("== lo que NO se reescribe ==");
		expect("un host ajeno se queda donde esta", WaveHttp.throughMirror(
				HttpRequest.newBuilder(URI.create("https://api.modrinth.com/v2/x")).GET().build())
				== null);
		expect("el propio espejo no se reescribe a si mismo", WaveHttp.throughMirror(
				HttpRequest.newBuilder(URI.create("https://wavechat-mirror.w4ve.workers.dev/api/x"))
						.GET().build()) == null);
		expect("un subdominio parecido no cuela", WaveHttp.throughMirror(
				HttpRequest.newBuilder(URI.create("https://api.w4ve.xyz.evil.com/x")).GET().build())
				== null);

		// Con red: lo mismo pedido por los dos nombres tiene que traer lo mismo.
		System.out.println("== el espejo de verdad (necesita red) ==");
		try {
			HttpRequest manifest = HttpRequest.newBuilder(
					URI.create("https://api.w4ve.xyz/v1/emotes/manifest.json"))
					.timeout(Duration.ofSeconds(20)).GET().build();
			String direct = WaveHttp.sendFollowing(manifest,
					java.net.http.HttpResponse.BodyHandlers.ofString()).body();
			java.net.http.HttpResponse<String> viaMirror = WaveHttp.sendFollowing(
					WaveHttp.throughMirror(manifest),
					java.net.http.HttpResponse.BodyHandlers.ofString());
			expect("el espejo contesta 200", viaMirror.statusCode() == 200);
			expect("y trae exactamente el mismo manifest (" + direct.length() + " caracteres)",
					direct.equals(viaMirror.body()));
			expect("y se identifica con x-wavechat-mirror",
					"api.w4ve.xyz".equals(viaMirror.headers()
							.firstValue("x-wavechat-mirror").orElse("")));
		} catch (Exception offline) {
			System.out.println("  (sin red o el espejo esta caido: " + offline + ")");
		}

		System.out.println(failures == 0 ? "hecho" : "hecho con " + failures + " fallos");
		if (failures > 0) {
			System.exit(1);
		}
	}
}
