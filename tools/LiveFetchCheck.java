import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import xyz.w4ve.wavemotes.client.WaveHttp;

/**
 * Downloads from api.w4ve.xyz down the mod's real HTTP path (WaveHttp), so the
 * network side of a build can be tested without opening the game.
 *
 * <p>Written for the kades case: he reports the same failure on 1.21.4 and asks
 * whether that build was tested. This runs the very code the jar carries.
 */
public final class LiveFetchCheck {
	public static void main(String[] args) throws Exception {
		String[] urls = {
			"https://api.w4ve.xyz/v1/emotes/manifest.json",
			"https://mine.w4ve.xyz/dl/wavechat-latest.json",
		};
		int bad = 0;
		for (String url : urls) {
			bad += fetch(url) ? 0 : 1;
		}
		// One real emote PNG, taken from the manifest itself.
		String manifest = body("https://api.w4ve.xyz/v1/emotes/manifest.json");
		int i = manifest.indexOf("\"file\"");
		if (i >= 0) {
			int a = manifest.indexOf('"', manifest.indexOf(':', i)) + 1;
			int b = manifest.indexOf('"', a);
			String file = manifest.substring(a, b);
			bad += fetch("https://api.w4ve.xyz/v1/emotes/" + file) ? 0 : 1;
		}
		System.out.println(bad == 0 ? "TODO OK" : bad + " FALLOS");
		System.exit(bad == 0 ? 0 : 1);
	}

	private static boolean fetch(String url) throws Exception {
		HttpRequest req = HttpRequest.newBuilder(URI.create(url))
				.timeout(Duration.ofSeconds(15)).GET().build();
		long t0 = System.currentTimeMillis();
		try {
			HttpResponse<byte[]> res = WaveHttp.send(req, HttpResponse.BodyHandlers.ofByteArray());
			long ms = System.currentTimeMillis() - t0;
			System.out.printf("  HTTP %d  %7d bytes  %s  %4d ms  %s%n",
					res.statusCode(), res.body().length, res.version(), ms, url);
			return res.statusCode() == 200;
		} catch (Exception e) {
			System.out.printf("  FALLO  %s -> %s%n", url, e);
			return false;
		}
	}

	private static String body(String url) throws Exception {
		HttpRequest req = HttpRequest.newBuilder(URI.create(url)).GET().build();
		return WaveHttp.send(req, HttpResponse.BodyHandlers.ofString()).body();
	}
}
