import xyz.w4ve.wavemotes.client.WaveHttp;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * The only HTTP path of the mod, with the retry inside.
 *
 * <p>The test that matters is the second one: a server that speaks plain HTTP is
 * brought up and asked for {@code https://}, which is literally what happens to
 * kades ({@code Unrecognized SSL message, plaintext connection?}). The HTTP/1.1
 * retry notice has to show up in the log; the retry failing too is the correct
 * outcome, because there really is no TLS on the other side.
 */
public final class HttpFallbackCheck {
	private static int failures;

	public static void main(String[] args) throws Exception {
		System.out.println("== una peticion normal sigue yendo ==");
		HttpRequest ok = HttpRequest.newBuilder(
						URI.create("https://api.w4ve.xyz/v1/emotes/manifest.json"))
				.timeout(Duration.ofSeconds(15))
				.GET()
				.build();
		HttpResponse<String> res = WaveHttp.sendFollowing(ok, HttpResponse.BodyHandlers.ofString());
		expect(res.statusCode() == 200, "manifest responde 200 (dio " + res.statusCode() + ")");
		expect(res.body().contains("emotes") || res.body().startsWith("{"),
				"y el cuerpo es el JSON del manifest");

		System.out.println("== el caso de kades: https contra algo que contesta en claro ==");
		// A normal HttpServer will not do: faced with a binary ClientHello it stays
		// quiet and what comes out is a timeout, not the kades error. What is needed
		// is somebody who answers text the moment you connect, which is how the
		// thing sitting in the middle of a connection behaves.
		ServerSocket rude = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
		Thread server = new Thread(() -> {
			while (!rude.isClosed()) {
				try (Socket client = rude.accept()) {
					client.getOutputStream().write(
							"HTTP/1.1 400 Bad Request\r\nConnection: close\r\n\r\n"
									.getBytes(StandardCharsets.US_ASCII));
					client.getOutputStream().flush();
				} catch (Exception ignored) {
					return;
				}
			}
		}, "rude-plaintext-server");
		server.setDaemon(true);
		server.start();
		try {
			HttpRequest bad = HttpRequest.newBuilder(
							URI.create("https://127.0.0.1:" + rude.getLocalPort() + "/x"))
					.timeout(Duration.ofSeconds(10))
					.GET()
					.build();
			WaveHttp.send(bad, HttpResponse.BodyHandlers.ofString());
			expect(false, "tenia que fallar: al otro lado no hay TLS");
		} catch (Exception e) {
			expect(e.toString().toLowerCase().contains("ssl")
							|| e.toString().toLowerCase().contains("plaintext"),
					"falla por TLS, que es el error de kades: " + e);
			System.out.println("  (arriba tiene que salir el aviso de reintento en HTTP/1.1)");
		} finally {
			rude.close();
		}

		System.out.println(failures == 0 ? "OK" : failures + " fallos");
		System.exit(failures == 0 ? 0 : 1);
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
