import java.util.LinkedHashMap;
import java.util.Map;

import xyz.w4ve.wavemotes.client.EmoteCatalog;
import xyz.w4ve.wavemotes.client.EmoteSync;

/**
 * Two servers, the same codepoints, different pictures.
 *
 * <p>This could not happen while the mod only ever talked to one place. It
 * became possible the day a client could talk to several, and it is the kind
 * of bug that never throws: you type {@code :monke:} and somebody else's emote
 * comes out, and nothing anywhere says why.
 *
 * <p>Every manifest numbers its emotes from {@code U+E000} upwards, so the
 * clash is not a coincidence to guard against, it is the normal case.
 */
public final class EmoteScopeCheck {

	static int failures = 0;

	static void check(String what, boolean ok, Object detail) {
		System.out.println((ok ? "  ok    " : "  FALLA ") + what
				+ (ok || detail == null ? "" : "  -> " + detail));
		if (!ok) {
			failures++;
		}
	}

	static Map<String, Integer> emotes(String... names) {
		Map<String, Integer> out = new LinkedHashMap<>();
		int point = 0xE000;
		for (String name : names) {
			out.put(name, point++);
		}
		return out;
	}

	public static void main(String[] args) {
		System.out.println("-- a cache of its own for each server --");
		String one = EmoteSync.keyFor("https://a.example/v1/emotes/manifest.json");
		String two = EmoteSync.keyFor("https://b.example/v1/emotes/manifest.json");
		check("two servers, two folders", !one.equals(two), one + " / " + two);
		check("the same one twice is the same folder",
				one.equals(EmoteSync.keyFor("https://a.example/v1/emotes/manifest.json")), null);
		check("the host is in the name, so a person can read it",
				one.startsWith("a.example-"), one);
		check("same host, different path, still different",
				!EmoteSync.keyFor("https://a.example/one/manifest.json")
						.equals(EmoteSync.keyFor("https://a.example/two/manifest.json")), null);
		check("a folder name cannot escape the folder",
				!one.contains("/") && !one.contains("..")
						&& !EmoteSync.keyFor("https://../../etc/manifest.json").contains(".."),
				EmoteSync.keyFor("https://../../etc/manifest.json"));
		check("no address at all is not a folder", EmoteSync.keyFor("").isEmpty(), null);

		System.out.println("-- the names of the last server do not stay behind --");
		EmoteCatalog.load();
		EmoteCatalog.mergeDynamic(emotes("serverone_a", "serverone_b"));
		check("what the first server published is there",
				EmoteCatalog.builtinInsert("serverone_a") != null, null);

		EmoteCatalog.mergeDynamic(emotes("servertwo_a"));
		check("and it is gone once you are somewhere else",
				EmoteCatalog.builtinInsert("serverone_a") == null,
				"typing :serverone_a: here would draw whatever this server put at U+E000");
		check("what this server publishes is there instead",
				EmoteCatalog.builtinInsert("servertwo_a") != null, null);
		check("and it is not offered twice",
				EmoteCatalog.builtinNames().stream()
						.filter(n -> n.equalsIgnoreCase("servertwo_a")).count() == 1,
				EmoteCatalog.builtinNames().stream()
						.filter(n -> n.equalsIgnoreCase("servertwo_a")).count());

		System.out.println("-- an old install is not made to download it all again --");
		// The folder of the address that was hardcoded before this existed. If
		// this ever stops matching, everybody with the mod re-downloads a
		// hundred and thirty emotes on their next join.
		String legacy = EmoteSync.keyFor(
				"https://api.w4ve.xyz/v1/emotes/manifest.json");
		check("the old address still lands in one readable folder",
				legacy.startsWith("api.w4ve.xyz-"), legacy);
		check("and it is stable between runs",
				legacy.equals(EmoteSync.keyFor(
						"https://api.w4ve.xyz/v1/emotes/manifest.json")), null);

		System.out.println("-- the emotes in the jar are not anybody's to take --");
		int builtin = EmoteCatalog.builtinNames().size();
		EmoteCatalog.mergeDynamic(emotes("something_else"));
		check("a server cannot remove the bundled ones",
				EmoteCatalog.builtinNames().size() == builtin, null);

		System.out.println();
		System.out.println(failures == 0 ? "OK" : failures + " FALLAN");
		if (failures > 0) {
			System.exit(1);
		}
	}
}
