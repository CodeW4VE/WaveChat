import xyz.w4ve.wavemotes.client.music.LocalFetch;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * What a fetch does when YouTube says no, without YouTube: a stand-in yt-dlp
 * answers what the real one answers, and writes down every call it gets.
 *
 * <p>The stand-in has to be the only yt-dlp around, so this starts itself again
 * with a home and a PATH of its own.
 */
public class FetchRetryCheck {
	static int fails = 0;

	static void check(String what, Object got, Object expected) {
		boolean ok = String.valueOf(got).equals(String.valueOf(expected));
		if (!ok) fails++;
		System.out.println((ok ? "  OK    " : "  FALLA ") + what + ": " + got
				+ (ok ? "" : " (esperaba " + expected + ")"));
	}

	static final String SCRIPT = """
			#!/bin/sh
			here=$(dirname "$0")
			[ "$1" = --version ] && { echo 2026.12.12; exit 0; }
			way=plain; out=; prev=; whole=no
			for a in "$@"; do
			  case "$a" in *m3u8*) way=hls;; --abort-on-unavailable-fragments) whole=yes;; esac
			  [ "$prev" = -o ] && out=$a
			  prev=$a
			done
			[ $way = hls ] && [ $whole = no ] && way=hls-con-huecos
			echo $way >> "$here/calls"
			answer=$(cat "$here/$way" 2>/dev/null || echo ok)
			base=${out%.*}
			case "$answer" in
			  ok) [ $way = plain ] && ext=webm || ext=mp4; echo audio > "$base.$ext"; exit 0;;
			  403) echo "ERROR: unable to download video data: HTTP Error 403: Forbidden" >&2; exit 1;;
			  bot) echo "ERROR: [youtube] x: Sign in to confirm you're not a bot." >&2; exit 1;;
			  noformat) echo "ERROR: [youtube] x: Requested format is not available." >&2; exit 1;;
			  gone) echo "ERROR: [youtube] x: Video unavailable" >&2; exit 1;;
			esac
			""";

	static Path bin;

	static String fetch(String plain, String hls) throws Exception {
		Files.writeString(bin.resolve("plain"), plain);
		Files.writeString(bin.resolve("hls"), hls);
		Files.deleteIfExists(bin.resolve("calls"));
		Path dir = Files.createTempDirectory(bin, "songs");
		String end;
		try {
			end = LocalFetch.fetch("https://www.youtube.com/watch?v=x", "x", dir)
					.getFileName().toString();
		} catch (java.io.IOException e) {
			end = e.getMessage();
		}
		return String.join("+", Files.readAllLines(bin.resolve("calls"))) + " = " + end;
	}

	public static void main(String[] args) throws Exception {
		if (args.length == 0) {
			Path home = Files.createTempDirectory("fetchretry");
			Path tools = Files.createDirectories(home.resolve(".local/bin"));
			Path fake = tools.resolve("yt-dlp");
			Files.writeString(fake, SCRIPT);
			fake.toFile().setExecutable(true);
			ProcessBuilder again = new ProcessBuilder(
					Path.of(System.getProperty("java.home"), "bin", "java").toString(),
					"-Duser.home=" + home, "-cp", System.getProperty("java.class.path"),
					"FetchRetryCheck", tools.toString()).inheritIO();
			again.environment().put("PATH", tools + ":/usr/bin:/bin");
			System.exit(again.start().waitFor());
		}
		bin = Path.of(args[0]);
		String refused = "YouTube is not answering this computer right now; "
				+ "ask whoever is playing it to add it";
		check("a la primera, una sola llamada", fetch("ok", "ok"), "plain = x.webm");
		check("403: la trae por HLS", fetch("403", "ok"), "plain+hls = x.mp4");
		check("403 en las dos: va a pedir ayuda", fetch("403", "403"), "plain+hls = " + refused);
		check("403 y sin HLS: tambien pide ayuda", fetch("403", "noformat"),
				"plain+hls = " + refused);
		check("no eres humano: HLS no cambia nada", fetch("bot", "ok"), "plain = " + refused);
		check("video borrado: no insiste", fetch("gone", "ok"),
				"plain = that video is not available");
		System.out.println(fails == 0 ? "\nTODO OK" : "\n" + fails + " FALLAN");
		System.exit(fails == 0 ? 0 : 1);
	}
}
