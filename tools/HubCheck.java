import java.util.List;

import xyz.w4ve.wavemotes.client.hub.Hub;
import xyz.w4ve.wavemotes.client.hub.HubDirectory;

/**
 * Finding a server's WaveChat, checked without a server and without a game.
 *
 * <p>What matters here is not that a good answer is read: it is that a bad one
 * is refused. A client that takes any 200 for a hub would hand somebody's
 * Minecraft session to a captive portal, and half the internet answers 200 to
 * everything.
 */
public final class HubCheck {

	static int failures = 0;

	static void check(String what, boolean ok) {
		System.out.println((ok ? "  ok    " : "  FALLA ") + what);
		if (!ok) {
			failures++;
		}
	}

	public static void main(String[] args) {
		System.out.println("-- reading a hello --");
		String hello = "{\"software\":\"wavechat-hub\",\"version\":\"1.0.0\","
				+ "\"public_url\":\"https://chat.example.com\","
				+ "\"capabilities\":{\"upload\":true,\"music\":false,\"dm\":true},"
				+ "\"endpoints\":{\"upload\":\"/v1/api/upload\",\"media\":\"/v1/media/\"}}";
		Hub hub = HubDirectory.parse("https://chat.example.com", hello);
		check("a hello is read", hub != null);
		check("what it can do comes with it", hub.can(Hub.UPLOAD) && hub.can(Hub.DM));
		check("and what it cannot", !hub.can(Hub.MUSIC));
		check("an endpoint is the base plus the path",
				"https://chat.example.com/v1/api/upload".equals(hub.endpoint("upload")));
		check("one it does not have is null", hub.endpoint("music") == null);
		check("and the caller's fallback is used instead",
				"https://old/".equals(hub.endpointOr("music", "https://old/")));

		System.out.println("-- music: jams with or without songs kept on the server --");
		Hub old = HubDirectory.parse("https://h", "{\"software\":\"wavechat-hub\",\"capabilities\":{\"music\":true},\"endpoints\":{}}");
		check("a hub from before the split keeps songs", old.keepsSongs());
		Hub jams = HubDirectory.parse("https://h", "{\"software\":\"wavechat-hub\",\"capabilities\":{\"music\":true,\"music_no_cache\":true},\"endpoints\":{}}");
		check("a jams-only hub keeps none, and still runs jams", !jams.keepsSongs() && jams.can(Hub.MUSIC));
		Hub cached = HubDirectory.parse("https://h", "{\"software\":\"wavechat-hub\",\"capabilities\":{\"music\":true,\"music_no_cache\":false},\"endpoints\":{}}");
		check("music_no_cache false means songs are kept", cached.keepsSongs());
		check("no music, nothing kept", !hub.keepsSongs());

		System.out.println("-- what must NOT be taken for a hub --");
		check("a captive portal answering 200",
				HubDirectory.parse("https://x", "<html>Sign in to the WiFi</html>") == null);
		check("some other JSON api",
				HubDirectory.parse("https://x", "{\"status\":\"ok\"}") == null);
		check("something that says it is other software",
				HubDirectory.parse("https://x",
						"{\"software\":\"something-else\"}") == null);
		check("an empty body", HubDirectory.parse("https://x", "") == null);
		check("a truncated body",
				HubDirectory.parse("https://x", "{\"software\":\"wavechat-") == null);

		System.out.println("-- a hub that answers oddly is still usable --");
		Hub odd = HubDirectory.parse("https://x",
				"{\"software\":\"wavechat-hub\",\"capabilities\":"
				+ "{\"upload\":\"perhaps\",\"dm\":true}}");
		check("a capability that is not yes or no is dropped, not fatal",
				odd != null && odd.can(Hub.DM) && !odd.can(Hub.UPLOAD));
		Hub noUrl = HubDirectory.parse("https://x.example",
				"{\"software\":\"wavechat-hub\"}");
		check("a hub that does not know its own name keeps the one we used",
				"https://x.example".equals(noUrl.base()));

		System.out.println("-- the TXT record --");
		check("hub= is read", "https://chat.example.com"
				.equals(HubDirectory.readTxt("\"hub=https://chat.example.com\"")));
		check("other records are ignored",
				HubDirectory.readTxt("\"v=spf1 include:_spf.google.com ~all\"") == null);
		check("a record with several words still works", "https://c.example"
				.equals(HubDirectory.readTxt("\"some=thing hub=https://c.example\"")));
		check("an empty hub= is not an address",
				HubDirectory.readTxt("\"hub=\"") == null);

		System.out.println("-- where it looks, and in what order --");
		List<String> order = HubDirectory.candidates("play.example.com",
				"https://written.example", "https://old.example");
		check("what the operator wrote goes first",
				order.get(0).equals("https://written.example"));
		check("the old single address goes last",
				order.get(order.size() - 1).equals("https://old.example"));
		check("a bare name gets https", HubDirectory
				.candidates("h", "chat.example.com", null).get(0)
				.equals("https://chat.example.com"));
		check("a trailing slash is not two addresses", HubDirectory
				.candidates("h", "https://a.example/", "https://a.example").size() == 1);

		if (args.length > 0) {
			// Against a hub that is really running, which is the only way to
			// find out that the two halves agree about the words they use.
			System.out.println("-- against a live hub: " + args[0] + " --");
			Hub live = HubDirectory.ask(args[0]);
			check("it answers and it is a hub", live != null);
			if (live != null) {
				System.out.println("        " + live);
				check("it says where uploads go", live.endpoint("upload") != null);
				check("it says where media is served", live.endpoint("media") != null);
			}
		}

		System.out.println();
		System.out.println(failures == 0 ? "OK" : failures + " FALLAN");
		if (failures > 0) {
			System.exit(1);
		}
	}
}
