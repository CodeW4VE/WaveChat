import xyz.w4ve.wavemotes.client.update.VersionCheck;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * The updater, without Minecraft: that the published JSON is understood, that it
 * decides correctly who has to update, and that when something goes wrong it
 * says WHAT went wrong.
 *
 * <p>Born out of the kades case (2026-08-13), who with 3.5.0 against a published
 * 3.8.0 was getting "No update pending" and stayed happy. The fault was in the
 * command, not in the JSON, so this checks both halves: the real JSON that is up
 * right now, and the reasons shown to the player.
 */
public final class UpdateCheck {
	private static final String URL = "https://mine.w4ve.xyz/dl/wavechat-latest.json";

	private static int failures;

	public static void main(String[] args) throws Exception {
		String live = get(URL);
		System.out.println("JSON publicado (" + live.length() + " bytes)");

		// The two versions that get shipped. If one falls out of the JSON, whoever
		// plays it is left with no updates and no idea.
		for (String mc : new String[] {"1.21", "1.21.4", "1.21.10"}) {
			VersionCheck.Release release = VersionCheck.parse(live, mc);
			System.out.println("  " + mc + " -> " + release.version() + "  " + release.url());
			expect(release.url().contains(release.version()),
					mc + ": el jar del enlace es el de la version anunciada");
			expect(release.url().startsWith("https://"), mc + ": el enlace va por https");
			expect(release.sha256() != null && release.sha256().length() == 64,
					mc + ": trae sha256 de 64 caracteres");
			// The kades case, exactly: 3.5.0 installed against what is up today.
			expect(VersionCheck.compare("3.5.0", release.version()) < 0,
					mc + ": 3.5.0 tiene que salir por debajo de lo publicado");
			expect(VersionCheck.compare(release.version(), release.version()) == 0,
					mc + ": el que ya tiene lo ultimo no baja nada");
		}

		// The reasons. All of these cases used to be the same "No update pending".
		expectReason(() -> VersionCheck.parse(live, "1.20.1"), "there is no build for Minecraft 1.20.1");
		expectReason(() -> VersionCheck.parse("<html>vaya</html>", "1.21"),
				"the versions JSON does not make sense");
		expectReason(() -> VersionCheck.parse("{\"1.21\":{\"version\":\"9.9.9\"}}", "1.21"),
				"the entry for 1.21 is incomplete or does not point to https");
		expectReason(() -> VersionCheck.parse(
						"{\"1.21\":{\"version\":\"9.9.9\",\"url\":\"http://mine.w4ve.xyz/x.jar\"}}",
						"1.21"),
				"the entry for 1.21 is incomplete or does not point to https");

		// An update is a program: without a fingerprint, or with a version that would
		// write outside mods/, there is no update.
		String sha = "a".repeat(64);
		expectReason(() -> VersionCheck.parse(
						"{\"1.21\":{\"version\":\"9.9.9\",\"url\":\"https://x.test/x.jar\"}}", "1.21"),
				"the entry for 1.21 has no fingerprint (sha256)");
		expectReason(() -> VersionCheck.parse(
						"{\"1.21\":{\"version\":\"9/../../x\",\"url\":\"https://x.test/x.jar\",\"sha256\":\"" + sha + "\"}}", "1.21"),
				"the entry for 1.21 has a version that is not one");
		expect(VersionCheck.parse("{\"1.21\":{\"version\":\"9.9.9\",\"url\":\"https://x.test/x.jar\",\"sha256\":\"" + sha + "\"}}", "1.21")
				.version().equals("9.9.9"), "una entrada completa se acepta");

		// Numbers and not text: 3.10.0 is newer than 3.9.0, and the +1.21.4 does not count.
		expect(VersionCheck.compare("3.9.0", "3.10.0") < 0, "3.9.0 < 3.10.0");
		expect(VersionCheck.compare("3.8.1+1.21.4", "3.8.1") == 0, "el sufijo +mc no cuenta");
		expect(VersionCheck.compare("3.8.1", "3.8.0") > 0, "3.8.1 > 3.8.0");

		System.out.println(failures == 0 ? "OK" : failures + " fallos");
		System.exit(failures == 0 ? 0 : 1);
	}

	private static String get(String url) throws Exception {
		HttpRequest request = HttpRequest.newBuilder(URI.create(url))
				.timeout(Duration.ofSeconds(15))
				.header("User-Agent", "WaveChat/UpdateCheck")
				.GET()
				.build();
		HttpResponse<String> response = HttpClient.newHttpClient()
				.send(request, HttpResponse.BodyHandlers.ofString());
		expect(response.statusCode() == 200, "el JSON responde 200 (dio " + response.statusCode() + ")");
		return response.body();
	}

	private static void expectReason(Runnable call, String expected) {
		try {
			call.run();
			expect(false, "tenia que fallar con: " + expected);
		} catch (RuntimeException e) {
			expect(expected.equals(e.getMessage()),
					"motivo \"" + e.getMessage() + "\" tenia que ser \"" + expected + "\"");
		}
	}

	private static void expect(boolean condition, String what) {
		if (!condition) {
			failures++;
			System.out.println("FALLA: " + what);
		} else {
			System.out.println("  ok: " + what);
		}
	}
}
