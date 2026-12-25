import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;

import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import xyz.w4ve.wavemotes.server.HubDoctor;
import xyz.w4ve.wavemotes.server.HubDoctor.Status;

/**
 * What an op is told when community chat is off (20-dic-2026, prueba 2: the
 * hub had an http address and only its log said so).
 *
 * <p>The problem texts here are copied from where they are really written:
 * {@code hub/native.py} in wavechat-server and {@code _configure_pairing} in
 * w4ve. If either changes its wording, this is where it shows.
 */
public final class HubDoctorCheck {

	static int failures = 0;

	static void check(String what, boolean ok, Object detail) {
		System.out.println((ok ? "  ok    " : "  FALLA ") + what + (ok || detail == null ? "" : "  -> " + detail));
		if (!ok) failures++;
	}

	static final String HUB_HTTPS = "[HTTPS-NEEDED] community chat needs an https:// public address, this hub has "
			+ "http://203.0.113.7. Fix: give it one (`w4ve configure wavechat-server "
			+ "--set public_url=https://...`, a free name.sslip.io works) or turn it off "
			+ "(`--set native_chat=no`). https://docs.w4ve.xyz/guide/w4ve/fixes.html#https-needed";
	static final String HUB_STALE = "[PAIRING-STALE] the pairing file W4VE writes is not there yet. Fix: "
			+ "`w4ve configure wavechat-server` and `w4ve restart`. https://docs.w4ve.xyz/guide/w4ve/fixes.html#pairing-stale";
	static final String W4VE_HTTPS = "[HTTPS-NEEDED] community chat and pairing need an https:// address; http://203.0.113.7 "
			+ "is not, so they stay off; fix: w4ve configure wavechat-server --set public_url=https://... "
			+ "(a free name like https://203-0-113-7.sslip.io works), or w4ve configure wavechat-server --set native_chat=no";

	static HubDoctor.Fetch never() {
		return url -> { throw new AssertionError("asked the hub when it should not have: " + url); };
	}

	public static void main(String[] args) throws Exception {
		System.out.println("-- the hub's own words --");
		Status https = HubDoctor.parse(HUB_HTTPS);
		check("an http hub is HTTPS-NEEDED", !https.ok() && https.code().equals("HTTPS-NEEDED"), https);
		check("the detail is the cause, without the code", https.detail().startsWith("community chat needs an https://")
				&& !https.detail().contains("[") && https.detail().endsWith("http://203.0.113.7"), https.detail());
		check("the fix is the fix, without the docs address", https.fix().startsWith("give it one (")
				&& https.fix().contains("native_chat=no") && !https.fix().contains("docs.w4ve.xyz"), https.fix());
		check("the link lands on its section", https.docs().equals(HubDoctor.DOCS + "#https-needed"), https.docs());
		Status stale = HubDoctor.parse(HUB_STALE);
		check("a missing pairing is PAIRING-STALE", stale.code().equals("PAIRING-STALE")
				&& stale.fix().equals("`w4ve configure wavechat-server` and `w4ve restart`"), stale);

		System.out.println("-- W4VE's words, written for the mod when it refuses to pair --");
		Status fromW4ve = HubDoctor.parse(W4VE_HTTPS);
		check("same code", fromW4ve.code().equals("HTTPS-NEEDED"), fromW4ve);
		check("'; fix:' splits it too", fromW4ve.detail().endsWith("so they stay off")
				&& fromW4ve.fix().startsWith("w4ve configure wavechat-server --set public_url="), fromW4ve);

		System.out.println("-- the plain cases --");
		check("nothing said is nothing wrong", HubDoctor.parse("").ok() && HubDoctor.parse(null).ok()
				&& HubDoctor.parse("   ").ok(), null);
		Status plain = HubDoctor.parse("native chat requires a community and W4VE service credential");
		check("a problem without a code is still said", !plain.ok() && plain.code().isEmpty()
				&& plain.detail().startsWith("native chat requires") && plain.docs().equals(HubDoctor.DOCS), plain);
		Status longOne = HubDoctor.parse("[HTTP-ROUTE] " + "x".repeat(2000));
		check("a long problem is clipped for chat", longOne.detail().length() <= 300, longOne.detail().length());
		check("the same problem twice is the same", https.sameAs(HubDoctor.parse(HUB_HTTPS))
				&& !https.sameAs(stale) && !https.sameAs(Status.OK), null);

		System.out.println("-- what /hello says --");
		check("ready is ok", HubDoctor.fromHello(JsonParser.parseString(
				"{\"native_chat\":{\"ready\":true,\"community\":\"c\"}}").getAsJsonObject()).ok(), null);
		Status notReady = HubDoctor.fromHello(JsonParser.parseString(
				"{\"native_chat\":{\"ready\":false,\"problem\":\"" + HUB_STALE + "\"}}").getAsJsonObject());
		check("not ready says the hub's reason", notReady.code().equals("PAIRING-STALE"), notReady);
		Status silent = HubDoctor.fromHello(JsonParser.parseString("{\"native_chat\":{\"ready\":false}}").getAsJsonObject());
		check("not ready without a reason still says something", !silent.ok() && !silent.detail().isEmpty(), silent);
		Status notHub = HubDoctor.fromHello(JsonParser.parseString("{\"hello\":\"world\"}").getAsJsonObject());
		check("an answer that is not a hub is HTTP-ROUTE", notHub.code().equals("HTTP-ROUTE"), notHub);

		System.out.println("-- asking the hub --");
		check("no pairing, no question", HubDoctor.probe("", never()).ok() && HubDoctor.probe(null, never()).ok(), null);
		check("W4VE's reason wins and nobody is asked", HubDoctor.current(W4VE_HTTPS, "https://chat.example.com", never())
				.code().equals("HTTPS-NEEDED"), null);
		Status down = HubDoctor.probe("https://chat.example.com/", url -> { throw new ConnectException("refused"); });
		check("a hub that does not answer is HTTP-UNREACHABLE, with its address", down.code().equals("HTTP-UNREACHABLE")
				&& down.detail().contains("https://chat.example.com") && !down.detail().contains(".com/"), down);
		Status cert = HubDoctor.probe("https://chat.example.com", url -> { throw new javax.net.ssl.SSLHandshakeException("PKIX"); });
		check("a bad certificate is HTTP-CERT", cert.code().equals("HTTP-CERT"), cert);
		Status gateway = HubDoctor.probe("https://chat.example.com", url -> { throw new IllegalStateException("status 502"); });
		check("a 502 says the hub behind is down", gateway.code().equals("HTTP-ROUTE")
				&& gateway.detail().contains("502") && gateway.fix().contains("w4ve status"), gateway);
		Status html = HubDoctor.probe("https://chat.example.com", url -> "<html>Welcome to nginx</html>");
		check("a web page instead of the hub is HTTP-ROUTE", html.code().equals("HTTP-ROUTE"), html);
		String[] asked = {""};
		HubDoctor.probe("https://chat.example.com//", url -> { asked[0] = url.toString(); return "{\"native_chat\":{\"ready\":true}}"; });
		check("it asks /hello once, without double slashes", asked[0].equals("https://chat.example.com/hello"), asked[0]);

		System.out.println("-- a real hub over HTTP --");
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		String[] answer = {"{\"software\":\"wavechat-hub\",\"native_chat\":{\"ready\":true}}"};
		int[] statusCode = {200};
		server.createContext("/hello", exchange -> {
			byte[] body = answer[0].getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(statusCode[0], body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		server.start();
		String base = "http://127.0.0.1:" + server.getAddress().getPort();
		try {
			check("a ready hub is ok", HubDoctor.probe(base, HubDoctor.http()).ok(), null);
			answer[0] = "{\"native_chat\":{\"ready\":false,\"problem\":\"" + HUB_STALE + "\"}}";
			Status real = HubDoctor.probe(base, HubDoctor.http());
			check("its reason comes through", real.code().equals("PAIRING-STALE"), real);
			statusCode[0] = 502; answer[0] = "Bad Gateway";
			Status bad = HubDoctor.probe(base, HubDoctor.http());
			check("a 502 from the web server is said as such", bad.code().equals("HTTP-ROUTE") && bad.detail().contains("502"), bad);
		} finally {
			server.stop(0);
		}
		Status gone = HubDoctor.probe(base, HubDoctor.http());
		check("and once it is gone, HTTP-UNREACHABLE", gone.code().equals("HTTP-UNREACHABLE"), gone);

		System.out.println("-- the line an op reads (real Minecraft components) --");
		net.minecraft.SharedConstants.tryDetectVersion();
		net.minecraft.server.Bootstrap.bootStrap();
		var message = Class.forName("xyz.w4ve.wavemotes.server.HubNotice").getDeclaredMethod("message", Status.class, Status.class);
		message.setAccessible(true);
		var line = (net.minecraft.network.chat.Component) message.invoke(null, https, null);
		String text = line.getString();
		check("it says what, with the code", text.startsWith("[WaveChat] Community chat is off: [HTTPS-NEEDED] community chat needs"), text);
		check("the fix is on its own line", text.contains("\nFix: give it one ("), text);
		check("ops know only they see it", text.endsWith("How to fix it  (only ops see this)"), text);
		java.util.List<net.minecraft.network.chat.ClickEvent> clicks = new java.util.ArrayList<>();
		line.visit((style, part) -> { if (style.getClickEvent() != null) clicks.add(style.getClickEvent()); return java.util.Optional.empty(); },
				net.minecraft.network.chat.Style.EMPTY);
		check("one click copies the fix, one opens the page", clicks.size() == 2
				&& clicks.get(0).getAction() == net.minecraft.network.chat.ClickEvent.Action.COPY_TO_CLIPBOARD
				&& clicks.get(0).getValue().equals(https.fix())
				&& clicks.get(1).getAction() == net.minecraft.network.chat.ClickEvent.Action.OPEN_URL
				&& clicks.get(1).getValue().equals(HubDoctor.DOCS + "#https-needed"), clicks);
		var noFix = (net.minecraft.network.chat.Component) message.invoke(null, HubDoctor.parse("native chat requires a community"), null);
		check("without a fix there is no empty Fix line", !noFix.getString().contains("Fix:"), noFix.getString());
		var back = (net.minecraft.network.chat.Component) message.invoke(null, Status.OK, https);
		check("and when it is back, it says so", back.getString().equals("[WaveChat] Community chat is working again."), back.getString());

		System.out.println(failures == 0 ? "OK" : failures + " FALLAN");
		System.exit(failures == 0 ? 0 : 1);
	}
}
