import xyz.w4ve.wavemotes.client.WaveHttp;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.spi.InetAddressResolver;
import java.net.spi.InetAddressResolverProvider;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.stream.Stream;

/**
 * The kades case reproduced whole, on this machine, and the way out of it.
 *
 * <p>Everything else about the mirror is checked without leaving the JVM: that a
 * URL is rewritten right, that a stranger's host is not. What nobody had ever
 * run is the path that actually saves the player: request dies in the handshake
 * -> retry on HTTP/1.1 dies too -> ask the mirror -> the image arrives.
 *
 * <p>To have that happen for real, two things are faked and nothing else:
 * a DNS provider that sends `api.w4ve.xyz` to this machine (that is what a
 * filter does), and a socket that answers the exact block page his provider
 * sends, in the clear, which is what makes Java say
 * {@code Unrecognized SSL message, plaintext connection?}. The mirror it then
 * reaches is the real one on workers.dev, so this needs network.
 */
public final class MirrorRescueCheck {
	private static final int PORT = 18443;
	private static int failures = 0;

	/** El filtro de kades, en pequeño: el nombre lleva a esta maquina. */
	public static final class Filter extends InetAddressResolverProvider {
		@Override
		public InetAddressResolver get(Configuration configuration) {
			return new InetAddressResolver() {
				@Override
				public Stream<InetAddress> lookupByName(String host, LookupPolicy policy)
						throws UnknownHostException {
					if ("api.w4ve.xyz".equalsIgnoreCase(host)) {
						return Stream.of(InetAddress.getByAddress(host,
								new byte[] {127, 0, 0, 1}));
					}
					return configuration.builtinResolver().lookupByName(host, policy);
				}

				@Override
				public String lookupByAddress(byte[] address) throws UnknownHostException {
					return configuration.builtinResolver().lookupByAddress(address);
				}
			};
		}

		@Override
		public String name() {
			return "wavechat-test-filter";
		}
	}

	private static void expect(String what, boolean ok) {
		System.out.println((ok ? "  OK   " : "  FALLA") + " " + what);
		if (!ok) {
			failures++;
		}
	}

	public static void main(String[] args) throws Exception {
		expect("el DNS de mentira esta puesto (api.w4ve.xyz -> 127.0.0.1)",
				"127.0.0.1".equals(InetAddress.getByName("api.w4ve.xyz").getHostAddress()));

		ServerSocket blocker = new ServerSocket(PORT);
		Thread door = new Thread(() -> {
			while (!blocker.isClosed()) {
				try (Socket client = blocker.accept()) {
					// Palabra por palabra lo que le contesta su red, antes de leer nada.
					client.getOutputStream().write(("HTTP/1.1 302 Found\r\n"
							+ "Location: https://www.safebrowse.io/warn.html?url=http://"
							+ "api.w4ve.xyz/&token=bbe55d5f\r\n"
							+ "Connection: close\r\nContent-Length: 0\r\n\r\n")
							.getBytes(StandardCharsets.US_ASCII));
					client.getOutputStream().flush();
				} catch (Exception done) {
					return;
				}
			}
		});
		door.setDaemon(true);
		door.start();

		System.out.println("== una descarga con el nombre bloqueado ==");
		long start = System.currentTimeMillis();
		HttpRequest manifest = HttpRequest.newBuilder(
				URI.create("https://api.w4ve.xyz:" + PORT + "/v1/emotes/manifest.json"))
				.timeout(Duration.ofSeconds(20)).GET().build();
		HttpResponse<String> answer =
				WaveHttp.sendFollowing(manifest, HttpResponse.BodyHandlers.ofString());
		System.out.println("  (tardo " + (System.currentTimeMillis() - start) + " ms)");
		expect("llega igual, por el espejo", answer.statusCode() == 200);
		expect("y es el manifest de verdad (" + answer.body().length() + " caracteres)",
				answer.body().contains("emotes") || answer.body().length() > 1000);
		expect("servido por el espejo, no por el bloqueador",
				"api.w4ve.xyz".equals(answer.headers()
						.firstValue("x-wavechat-mirror").orElse("")));

		System.out.println("== la segunda ya no pasa por el muro ==");
		long second = System.currentTimeMillis();
		HttpResponse<String> again =
				WaveHttp.sendFollowing(manifest, HttpResponse.BodyHandlers.ofString());
		long spent = System.currentTimeMillis() - second;
		System.out.println("  (tardo " + spent + " ms)");
		expect("sigue llegando", again.statusCode() == 200);
		expect("y ya no se pierde tiempo con los dos handshakes muertos", spent < 3000);

		blocker.close();
		System.out.println(failures == 0 ? "hecho" : "hecho con " + failures + " fallos");
		if (failures > 0) {
			System.exit(1);
		}
	}
}
