package xyz.w4ve.wavemotes.server;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Why community chat is off, said to the people who can fix it.
 *
 * <p>20-dic-2026, a clean install: the hub had an http address, community chat
 * stayed off, and the only place that said why was the hub's log. Players got a
 * plain chat with no reason and the admin had no idea anything was missing. The
 * hub and W4VE both already know the reason, with a code ("[HTTPS-NEEDED] ...
 * Fix: ..."); this turns it into a line an op sees on joining, with the fix and
 * a link to the page that explains it.
 *
 * <p>No Minecraft classes here, so it is checked without a server
 * ({@code tools/HubDoctorCheck.java}).
 */
public final class HubDoctor {

	public static final String DOCS = "https://docs.w4ve.xyz/guide/w4ve/fixes.html";
	private static final Pattern CODED = Pattern.compile("^\\[([A-Z][A-Z0-9-]{1,31})\\]\\s*(.*)$", Pattern.DOTALL);
	private static final Pattern TRAILING_URL = Pattern.compile("\\s*https?://\\S+\\s*$");
	private static final int MAX_TEXT = 300;

	/** What an op is told. {@code ok} means community chat works and there is nothing to say. */
	public record Status(boolean ok, String code, String detail, String fix) {
		public static final Status OK = new Status(true, "", "", "");

		/** The fixes page, on this code's section when there is one. */
		public String docs() {
			return code.isEmpty() ? DOCS : DOCS + "#" + code.toLowerCase(Locale.ROOT);
		}

		/** The same problem, said the same way: an op is told once, not every five minutes. */
		public boolean sameAs(Status other) {
			return other != null && ok == other.ok && code.equals(other.code) && detail.equals(other.detail);
		}
	}

	/** How {@link #probe} asks: the body of a GET, or an exception. Swapped in the check. */
	public interface Fetch {
		String get(URI url) throws Exception;
	}

	private HubDoctor() {}

	/**
	 * A problem as the hub or W4VE word it: {@code [CODE] what. Fix: how. https://docs...}.
	 * Without a code it is still said, just without a section to link to.
	 */
	public static Status parse(String problem) {
		String text = problem == null ? "" : problem.strip();
		if (text.isEmpty()) {
			return Status.OK;
		}
		String code = "";
		Matcher coded = CODED.matcher(text);
		if (coded.matches()) {
			code = coded.group(1);
			text = coded.group(2).strip();
		}
		text = TRAILING_URL.matcher(text).replaceAll("");
		String detail = text, fix = "";
		int at = indexOfFix(text);
		if (at >= 0) {
			detail = text.substring(0, at).strip();
			fix = text.substring(at).replaceFirst("(?i)^\\s*fix:\\s*", "").strip();
		}
		detail = trimEnd(clip(detail));
		fix = trimEnd(clip(fix));
		return new Status(false, code, detail.isEmpty() ? "community chat is off" : detail, fix);
	}

	/** Where "Fix:" starts, in either of the two ways the problems are written. */
	private static int indexOfFix(String text) {
		int at = text.indexOf(" Fix: ");
		if (at < 0) at = text.indexOf("; fix: ");
		if (at < 0) at = text.indexOf(" fix: ");
		return at < 0 ? -1 : at + 1;
	}

	private static String clip(String text) {
		return text.length() <= MAX_TEXT ? text : text.substring(0, MAX_TEXT - 1) + "…";
	}

	private static String trimEnd(String text) {
		return text.replaceAll("[\\s.;]+$", "");
	}

	/** What a hub's {@code /hello} says about community chat. */
	public static Status fromHello(JsonObject hello) {
		if (hello == null || !hello.has("native_chat") || !hello.get("native_chat").isJsonObject()) {
			return new Status(false, "HTTP-ROUTE", "the address answered, but not like a WaveChat hub",
					"check that the web server sends /hello to the hub, then `w4ve http check`");
		}
		JsonObject chat = hello.getAsJsonObject("native_chat");
		if (chat.has("ready") && chat.get("ready").isJsonPrimitive() && chat.get("ready").getAsBoolean()) {
			return Status.OK;
		}
		String problem = chat.has("problem") && chat.get("problem").isJsonPrimitive()
				? chat.get("problem").getAsString() : "";
		Status said = parse(problem);
		return said.ok() ? new Status(false, "", "the hub says community chat is not ready", "`w4ve doctor` on the hub's machine") : said;
	}

	/**
	 * Ask the hub this server is paired with. Never throws: a hub that does
	 * not answer is a problem to report, not a reason to break the server.
	 */
	public static Status probe(String hub, Fetch fetch) {
		String base = hub == null ? "" : hub.strip().replaceAll("/+$", "");
		if (base.isEmpty()) {
			return Status.OK;
		}
		try {
			String body = fetch.get(URI.create(base + "/hello"));
			return fromHello(JsonParser.parseString(body).getAsJsonObject());
		} catch (Exception unreachable) {
			String why = unreachable.getClass().getSimpleName();
			if (unreachable instanceof javax.net.ssl.SSLException) {
				return new Status(false, "HTTP-CERT", base + " has no certificate the game can check (" + why + ")",
						"point the name at this machine, open ports 80 and 443, and let Caddy get the certificate");
			}
			if (unreachable instanceof IllegalStateException && String.valueOf(unreachable.getMessage()).matches("status 50[234]")) {
				return new Status(false, "HTTP-ROUTE", base + "/hello answers " + unreachable.getMessage().substring(7)
						+ ": the web server is up but the hub behind it is not", "`w4ve status` on the hub's machine");
			}
			if (unreachable instanceof IllegalStateException || unreachable instanceof com.google.gson.JsonParseException) {
				String said = unreachable.getMessage() != null && unreachable.getMessage().startsWith("status ")
						? " (" + unreachable.getMessage() + ")" : "";
				return new Status(false, "HTTP-ROUTE", base + "/hello answered something that is not the hub" + said,
						"`w4ve http check` on the hub's machine");
			}
			return new Status(false, "HTTP-UNREACHABLE", "the hub at " + base + " does not answer (" + why + ")",
					"check the DNS record, the firewall (80/443) and that the web server is running");
		}
	}

	/** The real way to ask: a short GET, so a dead hub never holds a thread for long. */
	public static Fetch http() {
		HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
				.followRedirects(HttpClient.Redirect.NORMAL).build();
		return url -> {
			HttpRequest request = HttpRequest.newBuilder(url).timeout(Duration.ofSeconds(8))
					.header("Accept", "application/json").header("User-Agent", "wavechat-server-doctor/1").GET().build();
			HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() != 200) {
				throw new IllegalStateException("status " + response.statusCode());
			}
			String body = response.body();
			return body.length() > 65536 ? body.substring(0, 65536) : body;
		};
	}

	/**
	 * What to say, given what W4VE wrote and whether there is a pairing.
	 * W4VE's reason wins: when it refused to pair, there is no hub to ask.
	 */
	public static Status current(String w4veProblem, String pairedHub, Fetch fetch) {
		Status fromW4ve = parse(w4veProblem);
		if (!fromW4ve.ok()) {
			return fromW4ve;
		}
		return probe(pairedHub, fetch);
	}
}
