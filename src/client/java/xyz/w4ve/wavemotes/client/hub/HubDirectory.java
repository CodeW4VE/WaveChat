package xyz.w4ve.wavemotes.client.hub;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Hashtable;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.naming.directory.Attribute;
import javax.naming.directory.Attributes;
import javax.naming.directory.InitialDirContext;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.WaveHttp;

/**
 * Finding the WaveChat of the server you just joined.
 *
 * <p>Three ways, in this order, and the first one is the point:
 *
 * <ol>
 * <li><b>A DNS TXT record</b> at {@code _wavechat.<server host>}, holding
 *     {@code hub=https://chat.example.com}. Nothing is installed on the
 *     Minecraft server, which is the principle WaveChat was built on, and the
 *     owner of a server already owns its name.</li>
 * <li><b>What the operator wrote in the config</b>, host by host, for anybody
 *     playing on a bare IP or without control of the DNS.</li>
 * <li><b>The old single address</b> from before this existed, so an existing
 *     install keeps working exactly as it did.</li>
 * </ol>
 *
 * <p>Then the hub is asked what it is, once, and the answer is remembered by
 * host for the session.
 *
 * <p>⚠️ Everything here runs off the render thread. A DNS lookup on the render
 * thread freezes the game, which this mod has already paid for once.
 */
public final class HubDirectory {

	private HubDirectory() {}

	/** The name looked up, so it is written once and not three times. */
	public static final String PREFIX = "_wavechat.";

	private static final Map<String, Hub> KNOWN = new ConcurrentHashMap<>();
	private static final Set<String> ASKED = ConcurrentHashMap.newKeySet();

	private static volatile String currentHost = "";

	/** The hub of the server being played on, or {@code null}. */
	public static Hub current() {
		return KNOWN.get(currentHost);
	}

	public static Hub of(String host) {
		return host == null ? null : KNOWN.get(host.toLowerCase(Locale.ROOT));
	}

	/** Forget everything: used when the config changes under us. */
	public static void clear() {
		KNOWN.clear();
		ASKED.clear();
	}

	public static void remember(String host, Hub hub) {
		if (host != null && hub != null) {
			KNOWN.put(host.toLowerCase(Locale.ROOT), hub);
		}
	}

	/**
	 * Start looking for the hub of this server. Returns immediately.
	 *
	 * @param host    the address the player connected to
	 * @param written what the config says for this host, or null
	 * @param legacy  the old global address, used only if nothing else answers
	 */
	public static void discover(String host, String written, String legacy) {
		if (host == null || host.isEmpty()) {
			return;
		}
		String key = host.toLowerCase(Locale.ROOT);
		currentHost = key;
		if (KNOWN.containsKey(key) || !ASKED.add(key)) {
			return;
		}
		Thread worker = new Thread(() -> {
			try {
				Hub hub = resolve(key, written, legacy);
				if (hub != null) {
					KNOWN.put(key, hub);
					WaveMotes.LOGGER.info("[WaveChat] {} -> {}", key, hub);
				}
			} catch (Throwable error) {
				// Never fatal: a server with no WaveChat behind it is the
				// normal case, not a problem to report.
				WaveMotes.LOGGER.debug("[WaveChat] no hub for {}: {}", key,
						error.toString());
			}
		}, "wavechat-hub-discovery");
		worker.setDaemon(true);
		worker.start();
	}

	public static Hub resolve(String host, String written, String legacy) {
		for (String candidate : candidates(host, written, legacy)) {
			Hub hub = ask(candidate);
			if (hub != null) {
				return hub;
			}
		}
		return null;
	}

	/** Where to look, in order, without duplicates. */
	public static List<String> candidates(String host, String written, String legacy) {
		List<String> out = new ArrayList<>();
		add(out, written);
		add(out, txtRecord(host));
		add(out, legacy);
		return out;
	}

	private static void add(List<String> out, String value) {
		if (value == null || value.isBlank()) {
			return;
		}
		String url = value.trim();
		if (!url.startsWith("http://") && !url.startsWith("https://")) {
			url = "https://" + url;
		}
		while (url.endsWith("/")) {
			url = url.substring(0, url.length() - 1);
		}
		if (!out.contains(url)) {
			out.add(url);
		}
	}

	/**
	 * The TXT record, or null. Never throws: a machine with no DNS available,
	 * a name that does not exist and a record that says nothing all mean the
	 * same thing here.
	 */
	static String txtRecord(String host) {
		try {
			Hashtable<String, String> environment = new Hashtable<>();
			environment.put("java.naming.factory.initial",
					"com.sun.jndi.dns.DnsContextFactory");
			// Two seconds and one retry: this is on the way into a server.
			environment.put("com.sun.jndi.dns.timeout.initial", "2000");
			environment.put("com.sun.jndi.dns.timeout.retries", "1");
			InitialDirContext context = new InitialDirContext(environment);
			Attributes answer = context.getAttributes(PREFIX + host,
					new String[] {"TXT"});
			Attribute txt = answer.get("TXT");
			if (txt == null) {
				return null;
			}
			for (int index = 0; index < txt.size(); index++) {
				String value = readTxt(String.valueOf(txt.get(index)));
				if (value != null) {
					return value;
				}
			}
		} catch (Throwable ignored) {
			// No DNS, no record, no answer: all the same, all normal.
		}
		return null;
	}

	/** {@code "hub=https://x"} -> {@code https://x}. Quotes are DNS's, not ours. */
	public static String readTxt(String raw) {
		if (raw == null) {
			return null;
		}
		String value = raw.trim();
		if (value.startsWith("\"") && value.endsWith("\"") && value.length() > 1) {
			value = value.substring(1, value.length() - 1);
		}
		for (String part : value.split("\\s+")) {
			if (part.toLowerCase(Locale.ROOT).startsWith("hub=")) {
				String url = part.substring(4).trim();
				return url.isEmpty() ? null : url;
			}
		}
		return null;
	}

	/** Ask a candidate what it is. Anything that is not a hub answers null. */
	public static Hub ask(String base) {
		try {
			HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/hello"))
					.header("User-Agent", "WaveChat")
					.timeout(java.time.Duration.ofSeconds(6))
					.GET()
					.build();
			HttpResponse<String> response =
					WaveHttp.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() != 200) {
				return null;
			}
			return parse(base, response.body());
		} catch (Throwable error) {
			return null;
		}
	}

	/**
	 * Read a {@code /hello}. Returns null for anything that is not one.
	 *
	 * <p>Checking the {@code software} field matters: a domain that answers 200
	 * to everything (a captive portal, a parked page, an antivirus proxy) would
	 * otherwise be taken for a hub, and this mod has already been bitten by
	 * exactly that kind of middlebox.
	 */
	public static Hub parse(String base, String body) {
		try {
			JsonElement root = JsonParser.parseString(body);
			if (!root.isJsonObject()) {
				return null;
			}
			JsonObject object = root.getAsJsonObject();
			if (!object.has("software")
					|| !"wavechat-hub".equals(object.get("software").getAsString())) {
				return null;
			}
			Set<String> can = new java.util.LinkedHashSet<>();
			if (object.has("capabilities") && object.get("capabilities").isJsonObject()) {
				for (Map.Entry<String, JsonElement> entry
						: object.getAsJsonObject("capabilities").entrySet()) {
					try {
						if (entry.getValue().getAsBoolean()) {
							can.add(entry.getKey());
						}
					} catch (RuntimeException ignored) {
						// A capability that is not a yes or a no is not a
						// capability. Skipping it beats refusing the hub.
					}
				}
			}
			Map<String, String> endpoints = new LinkedHashMap<>();
			if (object.has("endpoints") && object.get("endpoints").isJsonObject()) {
				for (Map.Entry<String, JsonElement> entry
						: object.getAsJsonObject("endpoints").entrySet()) {
					try {
						endpoints.put(entry.getKey(), entry.getValue().getAsString());
					} catch (RuntimeException ignored) {
						// Same reasoning.
					}
				}
			}
			String declared = object.has("public_url")
					? object.get("public_url").getAsString() : "";
			// What it calls itself only wins if it is a real address: a hub
			// behind a tunnel often knows its name better than we do, and a
			// misconfigured one does not know it at all.
			String home = declared.startsWith("http") ? declared : base;
			return new Hub(home, "wavechat-hub",
					object.has("version") ? object.get("version").getAsString() : "",
					can, endpoints);
		} catch (Throwable error) {
			return null;
		}
	}
}
