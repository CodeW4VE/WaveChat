package xyz.w4ve.wavemotes.client;

import xyz.w4ve.wavemotes.WaveMotes;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The only place in the mod where HTTP is spoken.
 *
 * <p>There used to be five identical {@link HttpClient} instances spread around
 * (emotes, media, uploads, DMs, updates), copied from one another. Fixing the
 * kades case meant touching all five, which is exactly the reason this lives
 * here now.
 *
 * <p><b>The HTTP/1.1 retry is the fix, not a decoration.</b> The Java client
 * negotiates HTTP/2 over ALPN during the TLS handshake, and whatever sits in
 * the middle of a home connection (antivirus inspecting HTTPS, firewall, VPN)
 * usually knows how to read a plain handshake and chokes on ALPN. The symptom
 * is the kades one: the browser opens the URL, and the game says
 * {@code Unrecognized SSL message, plaintext connection?}. When the failure
 * smells like that, the request is repeated forcing HTTP/1.1.
 *
 * <p>The retry is safe even with POST: it only happens when the connection died
 * during the handshake, that is, before the server saw anything.
 *
 * <p><b>And when even that fails, the request is asked for by another name.</b>
 * kades' log (2026-08-17) closed the question: his network answers anything
 * addressed to {@code api.w4ve.xyz} with a SafeBrowse block page, in the clear,
 * on port 443. There is no HTTP version, no timeout and no header that gets
 * around a filter that blocks the NAME, so the mod carries a second one: the
 * same API served from {@code workers.dev}, which is Cloudflare's own domain
 * and far too big for a reputation filter to blacklist.
 */
public final class WaveHttp {
	private WaveHttp() {}

	private static final HttpClient FOLLOWING = build(HttpClient.Redirect.NORMAL, null);
	private static final HttpClient DIRECT = build(HttpClient.Redirect.NEVER, null);
	private static final HttpClient FOLLOWING_11 =
			build(HttpClient.Redirect.NORMAL, HttpClient.Version.HTTP_1_1);
	private static final HttpClient DIRECT_11 =
			build(HttpClient.Redirect.NEVER, HttpClient.Version.HTTP_1_1);

	/**
	 * Our hosts and where they hang inside the mirror. A host that is not here is
	 * not ours, and nothing of it is ever sent anywhere else.
	 */
	private static final Map<String, String> MIRRORED = Preset.mirrors();

	/** The mirror: {@code mirror/worker.js} in this repo, deployed on 2026-08-18. */
	private static final String MIRROR_HOST = "wavechat-mirror.w4ve.workers.dev";

	/** Headers the JDK refuses to let anyone set by hand. */
	private static final Set<String> NOT_OURS_TO_SET =
			Set.of("connection", "content-length", "expect", "host", "upgrade");

	/**
	 * Hosts already known to be blocked on this machine. Once the mirror saves one
	 * download, the rest of the session goes straight through it: otherwise every
	 * single image would pay two dead handshakes and their timeouts first.
	 */
	private static final Set<String> BLOCKED = ConcurrentHashMap.newKeySet();

	private static HttpClient build(HttpClient.Redirect redirects, HttpClient.Version version) {
		HttpClient.Builder builder = HttpClient.newBuilder()
				.connectTimeout(Duration.ofSeconds(10))
				.followRedirects(redirects);
		if (version != null) {
			builder.version(version);
		}
		return builder.build();
	}

	/** Request that does NOT follow redirects (media, uploads, DMs). */
	public static <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> handler)
			throws IOException, InterruptedException {
		return send(request, handler, DIRECT, DIRECT_11);
	}

	/** Peticion que sigue redirecciones (manifest de emotes, JSON de versiones). */
	public static <T> HttpResponse<T> sendFollowing(HttpRequest request,
			HttpResponse.BodyHandler<T> handler) throws IOException, InterruptedException {
		return send(request, handler, FOLLOWING, FOLLOWING_11);
	}

	private static <T> HttpResponse<T> send(HttpRequest request,
			HttpResponse.BodyHandler<T> handler, HttpClient primary, HttpClient fallback)
			throws IOException, InterruptedException {
		String host = host(request);
		if (BLOCKED.contains(host)) {
			HttpRequest mirrored = throughMirror(request);
			if (mirrored != null) {
				return primary.send(mirrored, handler);
			}
		}
		try {
			return primary.send(request, handler);
		} catch (IOException e) {
			if (!looksLikeHandshake(e)) {
				throw e;
			}
			WaveMotes.LOGGER.warn("[WaveChat] {} failed during the handshake ({}); retrying "
					+ "with HTTP/1.1 forced in case ALPN is what breaks it.", host, e.toString());
			try {
				HttpResponse<T> response = fallback.send(request, handler);
				WaveMotes.LOGGER.warn("[WaveChat] HTTP/1.1 DOES work. Something on this machine or "
						+ "on this network chokes on HTTP/2 (antivirus with HTTPS inspection, "
						+ "firewall or VPN).");
				return response;
			} catch (IOException stillBroken) {
				if (!looksLikeHandshake(stillBroken)) {
					throw stillBroken;
				}
				HttpRequest mirrored = throughMirror(request);
				if (mirrored == null) {
					throw stillBroken;
				}
				WaveMotes.LOGGER.warn("[WaveChat] the handshake with {} dies no matter the HTTP "
						+ "version, which is what a filter blocking the name looks like; asking "
						+ "for the same thing through {} instead.", host, MIRROR_HOST);
				HttpResponse<T> response = primary.send(mirrored, handler);
				if (BLOCKED.add(host)) {
					WaveMotes.LOGGER.warn("[WaveChat] the mirror DOES work: {} is blocked on this "
							+ "network and the rest of this session goes through {}. Everything "
							+ "works, but whatever filters it (ISP 'safe browsing', parental "
							+ "control, router or antivirus) is still worth turning off.",
							host, MIRROR_HOST);
				}
				return response;
			}
		}
	}

	private static String host(HttpRequest request) {
		String host = request.uri().getHost();
		return host == null ? "" : host.toLowerCase(Locale.ROOT);
	}

	/**
	 * The same request, asked for through the mirror, or {@code null} if the host
	 * is not one of ours (in which case there is nothing to mirror and nothing to
	 * redirect anywhere).
	 */
	public static HttpRequest throughMirror(HttpRequest request) {
		URI uri = request.uri();
		String prefix = MIRRORED.get(host(request));
		if (prefix == null) {
			return null;
		}
		StringBuilder mirrored = new StringBuilder("https://").append(MIRROR_HOST).append(prefix);
		mirrored.append(uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath());
		if (uri.getRawQuery() != null) {
			mirrored.append('?').append(uri.getRawQuery());
		}
		HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(mirrored.toString()))
				.method(request.method(),
						request.bodyPublisher().orElseGet(HttpRequest.BodyPublishers::noBody));
		request.timeout().ifPresent(builder::timeout);
		request.headers().map().forEach((name, values) -> {
			if (NOT_OURS_TO_SET.contains(name.toLowerCase(Locale.ROOT))) {
				return;
			}
			for (String value : values) {
				builder.header(name, value);
			}
		});
		return builder.build();
	}

	/**
	 * Whether the failure belongs to the handshake and not to the server. We look
	 * at the text because the same problem arrives sometimes as an
	 * {@code SSLException} and sometimes as a bare {@code IOException}, depending
	 * on where it dies.
	 */
	private static boolean looksLikeHandshake(Throwable error) {
		for (Throwable t = error; t != null; t = t.getCause()) {
			if (t.getClass().getName().startsWith("javax.net.ssl.")) {
				return true;
			}
			String message = t.getMessage();
			if (message != null) {
				String lower = message.toLowerCase(Locale.ROOT);
				if (lower.contains("unrecognized ssl message")
						|| lower.contains("plaintext connection")
						|| lower.contains("alpn")) {
					return true;
				}
			}
		}
		return false;
	}
}
