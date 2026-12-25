import net.minecraft.network.chat.Component;

import xyz.w4ve.wavemotes.client.music.ToolInstaller;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/**
 * Installing yt-dlp for somebody who does not have it.
 *
 * <p>This one deserves a real test more than most: it downloads a program from
 * the internet and leaves it ready to run on another person's computer. What is
 * checked is that what arrives matches the checksum published with it, and that
 * the result actually runs.
 *
 * <p>Needs network. It downloads about 30 MB into a temporary folder and deletes
 * it afterwards.
 */
public class ToolInstallCheck {
	static int fails = 0;

	static void check(String what, Object got, Object expected) {
		boolean ok = String.valueOf(got).equals(String.valueOf(expected));
		if (!ok) fails++;
		System.out.println((ok ? "  OK    " : "  FALLA ") + what + ": " + got
				+ (ok ? "" : " (esperaba " + expected + ")"));
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("wavechat-tool");
		try {
			System.out.println("descargando " + ToolInstaller.assetName()
					+ " (" + ToolInstaller.approximateSize() + ") en " + dir);
			long begin = System.currentTimeMillis();
			ToolInstaller.install(dir, message -> {
				String text = message.getString();
				if (!text.isEmpty()) {
					System.out.println("  ..     " + text);
				}
			});
			System.out.println("  ..     tardo " + (System.currentTimeMillis() - begin) / 1000 + " s");

			Path binary = dir.resolve(ToolInstaller.assetName());
			check("quedo el archivo", Files.isRegularFile(binary), true);
			System.out.println("  ..     pesa " + Files.size(binary) / 1048576 + " MB");
			check("no quedan restos a medias",
					Files.list(dir).filter(p -> p.toString().endsWith(".part")).count(), 0L);

			// Lo que de verdad importa: que el programa descargado FUNCIONE.
			Process process = new ProcessBuilder(binary.toString(), "--version")
					.redirectErrorStream(true).start();
			boolean done = process.waitFor(30, TimeUnit.SECONDS);
			check("arranca", done && process.exitValue() == 0, true);
			if (done) {
				String version = new String(process.getInputStream().readAllBytes()).strip();
				System.out.println("  ..     version " + version);
				check("dice una version", version.matches("\\d{4}\\.\\d{2}\\.\\d{2}.*"), true);
			}

			System.out.println(fails == 0 ? "\nTODO OK" : "\n" + fails + " FALLAN");
		} finally {
			try (var walk = Files.walk(dir)) {
				walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
					try { Files.deleteIfExists(p); } catch (Exception ignored) { }
				});
			}
		}
		if (fails > 0) System.exit(1);
	}
}
