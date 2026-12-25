import xyz.w4ve.wavemotes.client.NetDiagnostics;

import javax.net.ssl.SSLException;

import java.net.UnknownHostException;

/**
 * The network diagnostic, actually running against real hosts.
 *
 * <p>A diagnostic that gets it wrong is worse than not having one: it sends you
 * looking for the fault where it is not. The first version said that getting
 * text on 443 proved somebody was in the middle, and it turns out **Cloudflare
 * answers text there** (`HTTP/1.1 400` with `Server: cloudflare`). That was found
 * by running this, not by reading the code.
 *
 * <p>Look at the log OUTPUT, which is the product: against `api.w4ve.xyz` it has
 * to recognise Cloudflare, and against a host that does not exist it has to say
 * it does not resolve, without hanging and without throwing anything.
 *
 * <p>The part that does NOT need the network is checked properly, because it is
 * the part that closed the kades case (2026-08-18): reading his real block page
 * has to name the filter, and `mine.w4ve.xyz` must NOT be accused of a bad DNS
 * for pointing at our own machine, which is exactly what it does.
 */
public final class NetProbeCheck {
	private static int failures = 0;

	private static void expect(String what, boolean ok) {
		System.out.println((ok ? "  OK   " : "  FALLA") + " " + what);
		if (!ok) {
			failures++;
		}
	}

	/** La respuesta REAL que le llego a kades en el 443 (log del 17-ago, 23:36). */
	private static final String KADES = "HTTP/1.1 302 Found\r\n"
			+ "Location: https://www.safebrowse.io/warn.html?url=http://api.w4ve.xyz/&token=bbe55d5f\r\n"
			+ "Connection: close\r\nContent-Length: 0\r\n\r\n";

	/** Cloudflare hablado en claro en el 443: texto, pero NO hay nadie en medio. */
	private static final String CLOUDFLARE = "HTTP/1.1 400 Bad Request\r\n"
			+ "Server: cloudflare\r\nConnection: close\r\n\r\n";

	public static void main(String[] args) {
		System.out.println("== leer quien contesta en el 443 (sin red) ==");
		expect("el 302 de kades senala a safebrowse.io",
				"www.safebrowse.io".equals(NetDiagnostics.redirectHost(
						NetDiagnostics.header(KADES, "Location"), "api.w4ve.xyz")));
		expect("la cabecera se lee sin importar mayusculas",
				"cloudflare".equals(NetDiagnostics.header(CLOUDFLARE, "SERVER")));
		expect("Cloudflare en claro no es un redirect a ningun sitio",
				NetDiagnostics.redirectHost(NetDiagnostics.header(CLOUDFLARE, "location"),
						"api.w4ve.xyz") == null);
		expect("un redirect al MISMO host (http->https) no acusa a nadie",
				NetDiagnostics.redirectHost("https://api.w4ve.xyz/", "api.w4ve.xyz") == null);
		expect("una Location rota no revienta",
				NetDiagnostics.redirectHost("no es una url", "api.w4ve.xyz") == null);

		System.out.println("== de que hosts opinamos sobre el DNS ==");
		expect("api.w4ve.xyz: se espera Cloudflare",
				NetDiagnostics.dnsHint("api.w4ve.xyz").contains("104.x"));
		expect("mine.w4ve.xyz: NO se le acusa el DNS por no ser Cloudflare",
				NetDiagnostics.dnsHint("mine.w4ve.xyz").contains("NOT behind Cloudflare"));
		expect("de un host ajeno no se opina",
				NetDiagnostics.dnsHint("modrinth.com") == null);

		System.out.println("== filtro: que fallos merecen informe ==");
		System.out.println("  SSLException -> " + NetDiagnostics.worthReporting(
				new SSLException("Unrecognized SSL message, plaintext connection?")));
		System.out.println("  UnknownHost  -> " + NetDiagnostics.worthReporting(
				new UnknownHostException("api.w4ve.xyz")));
		System.out.println("  otra cosa    -> " + NetDiagnostics.worthReporting(
				new IllegalStateException("HTTP 404")));

		// The kades case, traced: the same error against the same host.
		System.out.println("== informe real contra api.w4ve.xyz ==");
		long start = System.currentTimeMillis();
		NetDiagnostics.report("https://api.w4ve.xyz/v1/media/x.png",
				new SSLException("Unrecognized SSL message, plaintext connection?"));
		System.out.println("  (tardo " + (System.currentTimeMillis() - start) + " ms)");

		// A host that does not exist: the report has to come out all the same, with no
		// exceptions.
		System.out.println("== informe contra un host inventado ==");
		NetDiagnostics.report("https://no-existe.w4ve.xyz/x.png",
				new UnknownHostException("no-existe.w4ve.xyz"));

		System.out.println(failures == 0 ? "hecho" : "hecho con " + failures + " fallos");
		if (failures > 0) {
			System.exit(1);
		}
	}
}
