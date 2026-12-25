package xyz.w4ve.wavemotes.client;

import xyz.w4ve.wavemotes.WaveMotes;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.StringJoiner;

/**
 * When a download fails on TLS, this leaves in the log whatever is needed to
 * tell whose problem it is, without asking anything of the person suffering it.
 *
 * <p>Born out of the kades case (2026-08-13): the browser on his machine opened
 * the URL just fine and the mod died with {@code Unrecognized SSL message,
 * plaintext connection?}. Getting to the bottom of it took several rounds on
 * Discord asking him to run commands, and it still was not closed.
 *
 * <p>It was this file that closed it (2026-08-18): port 443 on his machine
 * answered {@code HTTP/1.1 302} with {@code Location:
 * https://www.safebrowse.io/warn.html?url=http://api.w4ve.xyz/}, a block page
 * from a filtering service. Nothing about the mod, his Minecraft version or his
 * other mods. The lesson kept here: what settles the case is not the DNS, it is
 * WHO answers on 443, and a redirect to a domain that is not ours names the
 * culprit outright.
 *
 * <p>It fires once per host and only on a TLS or DNS failure: it is not a
 * periodic check and it sends nothing anywhere, it only writes to the log.
 */
public final class NetDiagnostics {
	private NetDiagnostics() {}

	private static final Set<String> ALREADY = new HashSet<>();

	/** True if the failure smells like the network and is worth the report. */
	public static boolean worthReporting(Throwable error) {
		for (Throwable t = error; t != null; t = t.getCause()) {
			String name = t.getClass().getName();
			if (name.startsWith("javax.net.ssl.") || name.equals("java.net.UnknownHostException")
					|| name.equals("java.net.ConnectException")) {
				return true;
			}
		}
		return false;
	}

	/**
	 * What a healthy DNS looks like for each host we own, or {@code null} when we
	 * do not know the host well enough to have an opinion.
	 *
	 * <p>This exists because of a false accusation of our own making: the first
	 * version told everybody that "104.x or 172.67.x are expected", and printed it
	 * for {@code mine.w4ve.xyz} too, which is NOT proxied and points straight at
	 * our own machine. So kades' log blamed his DNS while his IP was the right
	 * one. Better to say nothing than to point at the wrong thing.
	 */
	public static String dnsHint(String host) {
		String hint = Preset.expected(host.toLowerCase(Locale.ROOT));
		if (hint.isEmpty()) {
			// A host nobody wrote an expectation for: saying nothing is the
			// right answer, and it is the reason this method exists.
			return null;
		}
		return hint + " If the line above says otherwise, the DNS on this "
				+ "machine is handing back a server that is not the right one "
				+ "(the browser can still be fine: it usually uses DNS-over-HTTPS "
				+ "and not the system one).";
	}

	/**
	 * Writes the report if it applies. Never throws: this is diagnostics, it
	 * cannot turn a failed download into a crash.
	 */
	public static void report(String url, Throwable error) {
		try {
			if (!worthReporting(error)) {
				return;
			}
			String host = URI.create(url).getHost();
			if (host == null) {
				return;
			}
			synchronized (ALREADY) {
				if (!ALREADY.add(host)) {
					return; // uno por host y por sesion: no llenamos el log
				}
			}
			StringJoiner ips = new StringJoiner(", ");
			try {
				for (InetAddress address : InetAddress.getAllByName(host)) {
					ips.add(address.getHostAddress());
				}
			} catch (Exception e) {
				ips.add("does not resolve (" + e.getClass().getSimpleName() + ")");
			}
			WaveMotes.LOGGER.warn("[WaveChat] network diagnostic for {}: {}", host, ips);
			WaveMotes.LOGGER.warn("[WaveChat] error: {}", error.toString());
			String hint = dnsHint(host);
			if (hint != null) {
				WaveMotes.LOGGER.warn("[WaveChat] {}", hint);
			}
			WaveMotes.LOGGER.warn("[WaveChat] system proxy: http={} https={} socks={}",
					System.getProperty("http.proxyHost", "none"),
					System.getProperty("https.proxyHost", "none"),
					System.getProperty("socksProxyHost", "none"));
			probe(host);
		} catch (Throwable ignored) {
			// Not one log line is worth a crash.
		}
	}

	/**
	 * Who the game is really talking to on port 443.
	 *
	 * <p>Needed because the kades case survived the first diagnostic: DNS gives him
	 * the right Cloudflare IPs and the TLS still dies with
	 * {@code Unrecognized SSL message, plaintext connection?}. When the name
	 * resolves fine but TLS never starts, whoever answers is not the server, and
	 * there are two ways to see it:
	 *
	 * <ul>
	 *   <li>if the handshake DOES complete here, the certificate says who signed
	 *       it. An antivirus or a firewall inspecting HTTPS injects its own CA
	 *       ("Kaspersky", "ESET", "Bitdefender", "Fortinet"...), and there is the
	 *       culprit with a first and last name;</li>
	 *   <li>if it does not start, the first bytes arriving in the clear are
	 *       usually the block page or the error of whoever is intercepting.</li>
	 * </ul>
	 *
	 * <p>One extra connection, once per host and only after a failure. It sends no
	 * player data: just a {@code HEAD /}.
	 */
	private static void probe(String host) {
		try (SSLSocket socket = (SSLSocket) SSLSocketFactory.getDefault().createSocket()) {
			socket.connect(new InetSocketAddress(host, 443), 5000);
			socket.setSoTimeout(5000);
			socket.startHandshake();
			Certificate[] chain = socket.getSession().getPeerCertificates();
			X509Certificate top = (X509Certificate) chain[chain.length - 1];
			WaveMotes.LOGGER.warn("[WaveChat] the manual TLS DOES work; the chain is signed by: {}",
					top.getIssuerX500Principal().getName());
			WaveMotes.LOGGER.warn("[WaveChat] if that name is not a public CA (an "
					+ "antivirus, a firewall or something corporate shows up), that is what breaks "
					+ "the game's connection.");
		} catch (Throwable tls) {
			WaveMotes.LOGGER.warn("[WaveChat] the manual TLS does not work either: {}", tls.toString());
			plainProbe(host);
		}
	}

	/**
	 * Who the thing answering on 443 claims to be.
	 *
	 * <p>Careful with what looks obvious and is not: Cloudflare, spoken to in the
	 * clear on its HTTPS port, answers {@code HTTP/1.1 400 Bad Request} with
	 * {@code Server: cloudflare} (verified 2026-08-14), and so does our own nginx.
	 * Which means getting text there does NOT prove somebody is in the middle.
	 *
	 * <p>What does prove it is a redirect to a domain that is not the one asked
	 * for: that is a block page, and its host is the name of the filter. That is
	 * how kades' case was closed.
	 */
	private static void plainProbe(String host) {
		try (Socket socket = new Socket()) {
			socket.connect(new InetSocketAddress(host, 443), 5000);
			socket.setSoTimeout(5000);
			socket.getOutputStream().write(
					("HEAD / HTTP/1.1\r\nHost: " + host + "\r\nConnection: close\r\n\r\n")
							.getBytes(StandardCharsets.US_ASCII));
			socket.getOutputStream().flush();
			// A whole kilobyte and several reads: the Location header is the piece that
			// names the culprit and it is long, so a single 256 byte read can cut it off.
			byte[] buffer = new byte[1024];
			int read = 0;
			try {
				int n;
				while (read < buffer.length
						&& (n = socket.getInputStream().read(buffer, read, buffer.length - read)) > 0) {
					read += n;
				}
			} catch (Throwable partial) {
				// A timeout after reading something still leaves us the answer.
			}
			if (read <= 0) {
				WaveMotes.LOGGER.warn("[WaveChat] port 443 on {} answers nothing when spoken to in "
						+ "the clear, so the problem is the TLS on this machine.", host);
				return;
			}
			String raw = new String(buffer, 0, read, StandardCharsets.US_ASCII);
			WaveMotes.LOGGER.warn("[WaveChat] port 443 on {} answers: {}", host, sanitise(raw));

			String elsewhere = redirectHost(header(raw, "location"), host);
			if (elsewhere != null) {
				WaveMotes.LOGGER.warn("[WaveChat] that is a block page: whatever answers for {} on "
						+ "this network sends the connection to {} instead. That filter (an ISP "
						+ "'safe browsing' service, a parental control, the router or an antivirus) "
						+ "is what breaks the mod, and no version of it can get around that: it has "
						+ "to be turned off, or asked to stop blocking %s.", host, elsewhere,
						Preset.DOMAIN);
				return;
			}
			String server = header(raw, "server");
			String kind = server == null ? "" : server.toLowerCase(Locale.ROOT);
			if (kind.contains("cloudflare") || kind.contains("nginx")) {
				WaveMotes.LOGGER.warn("[WaveChat] that is our real server ({} answers like that "
						+ "when spoken to in the clear), which means what breaks is the TLS on this "
						+ "machine: antivirus with HTTPS inspection, firewall or VPN.", server);
			} else {
				WaveMotes.LOGGER.warn("[WaveChat] that is NOT our server: {} should answer as "
						+ "'Server: cloudflare' or 'Server: nginx'. Whoever answers there is the one "
						+ "in the middle.", host);
			}
		} catch (Throwable e) {
			WaveMotes.LOGGER.warn("[WaveChat] could not speak in the clear to 443 either: {}",
					e.toString());
		}
	}

	/** The value of an HTTP header inside a raw answer, case insensitive. */
	public static String header(String raw, String name) {
		String needle = name.toLowerCase(Locale.ROOT) + ":";
		for (String line : raw.split("\r\n|\n")) {
			if (line.toLowerCase(Locale.ROOT).startsWith(needle)) {
				return line.substring(needle.length()).trim();
			}
		}
		return null;
	}

	/**
	 * The host a {@code Location} points at when it is somewhere else, which is
	 * what turns "some text arrived" into "this is the filter, and it is called
	 * this".
	 */
	public static String redirectHost(String location, String host) {
		if (location == null || location.isEmpty()) {
			return null;
		}
		try {
			String target = URI.create(location).getHost();
			if (target == null || target.equalsIgnoreCase(host)) {
				return null;
			}
			return target;
		} catch (Throwable badUri) {
			return null;
		}
	}

	/** The answer as one printable log line. */
	private static String sanitise(String raw) {
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < raw.length(); i++) {
			char c = raw.charAt(i);
			text.append(c >= 32 && c < 127 ? c : c == '\n' ? '|' : '.');
		}
		return text.toString();
	}
}
