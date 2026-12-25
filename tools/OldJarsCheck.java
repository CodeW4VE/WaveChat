import java.nio.file.*;
import java.util.zip.*;
import xyz.w4ve.wavemotes.client.update.OldJars;

/** The jar Windows would not let go of: noted, and deleted on the next start only if it is ours and older. */
public final class OldJarsCheck {
	private static int failures;

	public static void main(String[] args) throws Exception {
		Path root = Files.createTempDirectory("oldjars"), mods = Files.createDirectories(root.resolve("mods"));
		Path note = root.resolve("config/wavechat/old-jar.txt");
		check("nothing noted, nothing deleted", !OldJars.deleteNoted(note, mods, "5.1.0+1.21"));

		Path old = jar(mods.resolve("wavechat-5.0.5+1.21.jar"), "wavechat", "5.0.5+1.21");
		check("noted", OldJars.noteForLater(note, old));
		check("older WaveChat goes", OldJars.deleteNoted(note, mods, "5.1.0+1.21") && !Files.exists(old));
		check("and the note with it", !Files.exists(note));

		keeps("the running version stays", note, mods, jar(mods.resolve("wavechat-a.jar"), "wavechat", "5.1.0+1.21"));
		keeps("a newer one stays", note, mods, jar(mods.resolve("wavechat-b.jar"), "wavechat", "5.2.0+1.21"));
		keeps("another mod stays", note, mods, jar(mods.resolve("sodium.jar"), "sodium", "0.1.0"));

		Path outside = jar(root.resolve("wavechat-5.0.5.jar"), "wavechat", "5.0.5");
		Files.writeString(note, "../wavechat-5.0.5.jar");
		check("nothing outside mods/", !OldJars.deleteNoted(note, mods, "5.1.0") && Files.exists(outside));

		String src = Files.readString(source("src/client/java/xyz/w4ve/wavemotes/client/update/OldJars.java"));
		check("no helper process", !src.contains("ProcessBuilder") && !src.toLowerCase().contains("powershell"));
		String beat = Files.readString(source("src/client/java/xyz/w4ve/wavemotes/client/music/JamPresence.java"));
		check("the hub only hears of helpers who said yes", beat.contains("FetchRelay.helps() && LocalFetch.available()"));
		String relay = Files.readString(source("src/client/java/xyz/w4ve/wavemotes/client/music/FetchRelay.java"));
		check("a job is refused without a yes", relay.contains("if (!helps() ||"));
		String config = Files.readString(source("src/client/java/xyz/w4ve/wavemotes/client/WaveMotesConfig.java"));
		check("nobody helps by default", config.contains("musicHelpOthers = \"ask\""));

		System.out.println(failures == 0 ? "OK" : failures + " fallo(s)");
		System.exit(failures == 0 ? 0 : 1);
	}

	private static void keeps(String what, Path note, Path mods, Path jar) {
		OldJars.noteForLater(note, jar);
		check(what, !OldJars.deleteNoted(note, mods, "5.1.0+1.21") && Files.exists(jar));
	}

	private static Path source(String path) {
		for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent())
			if (Files.exists(dir.resolve(path))) return dir.resolve(path);
		return Path.of(System.getProperty("wavechat.root", System.getProperty("user.home") + "/Proyectos/wavemotes")).resolve(path);
	}

	private static Path jar(Path file, String id, String version) throws Exception {
		try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(file))) {
			out.putNextEntry(new ZipEntry("fabric.mod.json"));
			out.write(("{\"id\":\"" + id + "\",\"version\":\"" + version + "\"}").getBytes());
			out.closeEntry();
		}
		return file;
	}

	private static void check(String what, boolean ok) {
		if (!ok) failures++;
		System.out.println((ok ? "  ok   " : "  FALLA ") + what);
	}
}
