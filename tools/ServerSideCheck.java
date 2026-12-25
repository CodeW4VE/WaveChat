import xyz.w4ve.wavemotes.server.ServerConfig;
import xyz.w4ve.wavemotes.server.ServerEmotes;

/**
 * The half of the jar that runs on a server, checked without one.
 *
 * <p>Two things are worth being strict about here, and neither is the happy
 * path. A config file somebody edited badly must not stop a server from
 * starting, and rewriting other people's chat messages must never do more than
 * it was asked to.
 */
public final class ServerSideCheck {

	static int failures = 0;

	static void check(String what, boolean ok, Object detail) {
		System.out.println((ok ? "  ok    " : "  FALLA ") + what
				+ (ok || detail == null ? "" : "  -> " + detail));
		if (!ok) {
			failures++;
		}
	}

	public static void main(String[] args) throws Exception {
		System.out.println("-- a config with comments in it --");
		String config = """
				{
				  // where our WaveChat is
				  "hub": "https://chat.example.com",
				  "expand_shortcodes": true
				}
				""";
		String stripped = ServerConfig.strip(config);
		check("the comments are gone", !stripped.contains("//where")
				&& !stripped.contains("// where"), stripped);
		check("and the address survived",
				stripped.contains("https://chat.example.com"), stripped);
		// The one that bites: a URL is full of slashes.
		check("a // inside a string is not a comment",
				ServerConfig.strip("{\"hub\": \"https://a.example/x\"}")
						.contains("https://a.example/x"), null);
		check("an escaped quote does not end the string",
				ServerConfig.strip("{\"a\": \"say \\\" // no\", \"b\": 1}")
						.contains("// no"), null);

		System.out.println("-- rewriting a message --");
		java.nio.file.Path list = java.nio.file.Files.createTempFile("server-emotes", ".json");
		java.nio.file.Files.writeString(list, "{\"emotes\":[{\"name\":\"monke\",\"codepoint\":\"U+E012\",\"file\":\"a.png\"},"
				+ "{\"name\":\"LieMeter\",\"codepoint\":\"E013\",\"active\":true},"
				+ "{\"name\":\"old\",\"codepoint\":\"U+E014\",\"retired\":true}]}");
		ServerEmotes.load(list);
		check("the owner's list was read, without the retired one", ServerEmotes.size() == 2,
				ServerEmotes.size());
		String out = ServerEmotes.expand("hello :monke: there", 8);
		check("a shortcode becomes one glyph", !out.contains(":monke:")
				&& out.length() < "hello :monke: there".length(), out);
		check("and the rest of the message is untouched",
				out.startsWith("hello ") && out.endsWith(" there"), out);

		System.out.println("-- what must NOT be rewritten --");
		check("a name nobody has", ServerEmotes.expand("say :nothing_here: ok", 8)
				.equals("say :nothing_here: ok"), null);
		check("a clock time", ServerEmotes.expand("meet at 10:30:00", 8)
				.equals("meet at 10:30:00"), null);
		check("a message with no colons at all",
				ServerEmotes.expand("just talking", 8).equals("just talking"), null);
		check("nothing, when it is off (max 0)",
				ServerEmotes.expand("hi :monke:", 0).equals("hi :monke:"), null);
		check("null is not a crash", ServerEmotes.expand(null, 8) == null, null);

		System.out.println("-- the cap, which only a server can enforce --");
		StringBuilder spam = new StringBuilder();
		for (int i = 0; i < 50; i++) {
			spam.append(":monke:");
		}
		String capped = ServerEmotes.expand(spam.toString(), 8);
		check("past the cap they stay as readable text",
				capped.contains(":monke:"), null);
		long glyphs = capped.codePoints().filter(c -> c >= 0xE000 && c <= 0xF8FF).count();
		check("and exactly the cap were turned into pictures", glyphs == 8, glyphs);

		System.out.println("-- a quote that nobody actually said --");
		xyz.w4ve.wavemotes.server.ReplyGuard.forgetAll();
		xyz.w4ve.wavemotes.server.ReplyGuard.remember("Hugo", "hello everyone");
		xyz.w4ve.wavemotes.server.ReplyGuard.remember("kades", "morning");

		check("an ordinary message is not a reply",
				xyz.w4ve.wavemotes.server.ReplyGuard.check("just talking")
						== xyz.w4ve.wavemotes.server.ReplyGuard.Verdict.NOT_A_REPLY, null);
		check("a real quote passes",
				xyz.w4ve.wavemotes.server.ReplyGuard.check(
						"\u21aa Hugo: hello everyone | hi back")
						== xyz.w4ve.wavemotes.server.ReplyGuard.Verdict.GENUINE, null);
		check("a shortened quote passes too, because the client cuts it",
				xyz.w4ve.wavemotes.server.ReplyGuard.check(
						"\u21aa Hugo: hello ever | hi back")
						== xyz.w4ve.wavemotes.server.ReplyGuard.Verdict.GENUINE, null);
		// The one this exists for.
		check("words put in somebody's mouth are caught",
				xyz.w4ve.wavemotes.server.ReplyGuard.check(
						"\u21aa Hugo: I will pay for everyone | thanks!")
						== xyz.w4ve.wavemotes.server.ReplyGuard.Verdict.INVENTED,
				"anybody could type this and it would look like Hugo said it");
		check("somebody who has not spoken at all is UNKNOWN, not a liar",
				xyz.w4ve.wavemotes.server.ReplyGuard.check(
						"\u21aa Nobody: something | hm")
						== xyz.w4ve.wavemotes.server.ReplyGuard.Verdict.UNKNOWN,
				"their message may simply have scrolled out of memory");

		String defused = xyz.w4ve.wavemotes.server.ReplyGuard.defuse(
				"\u21aa Hugo: I will pay for everyone | thanks!");
		check("defusing keeps the words", defused.contains("thanks!"), defused);
		check("and drops the arrow", defused.indexOf('\u21aa') < 0, defused);
		check("saying whose claim it was", defused.contains("Hugo"), defused);

		System.out.println();
		System.out.println(failures == 0 ? "OK" : failures + " FALLAN");
		if (failures > 0) {
			System.exit(1);
		}
	}
}
