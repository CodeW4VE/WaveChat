package xyz.w4ve.wavemotes.client.update;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.fabricmc.loader.api.FabricLoader;
import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.WaveChatPaths;

/**
 * Old WaveChat jars out of {@code mods/}, so updating does not leave a pile behind.
 *
 * <p>Up to 5.0.5 the updater renamed the running jar to {@code .jar.disabled}: one more file per
 * update (PyraLeft found four WaveChats in his folder, 14-dic). Now the running jar is deleted, and
 * on start the {@code .disabled} copies earlier updates left are swept, also the ones from when the
 * mod was called WaveMotes. Same file as WaveMap's {@code client/update/OldJars}.
 */
public final class OldJars {
	private OldJars() {}

	/** File name prefixes worth opening: the sweep never reads the other mods' jars. */
	private static final List<String> PREFIXES = List.of("wavechat", "wavemotes");
	/** Mod ids that count as "an old me". */
	private static final Set<String> IDS = Set.of(WaveMotes.MOD_ID, "wavemotes");

	/**
	 * Deletes the jar that is running, now that {@code installed} is in {@code mods/}. On Linux and
	 * macOS it goes at once (the game keeps reading it through the open file). On Windows the game
	 * holds it locked: its name is noted and {@link #sweep()} deletes it on the next start.
	 *
	 * @return true when it is gone or will be on the next start; false means the player has to
	 *         delete it by hand
	 */
	static boolean removeRunning(Path installed) {
		Path current = runningJar();
		if (current == null) {
			// Inside another jar (jar-in-jar) or loaded some odd way: not ours to delete.
			return false;
		}
		if (!Files.isRegularFile(current)
				|| current.toAbsolutePath().equals(installed.toAbsolutePath())) {
			return true;
		}
		try {
			Files.delete(current);
			WaveMotes.LOGGER.info("[WaveChat] old jar deleted: {}", current.getFileName());
			return true;
		} catch (Exception e) {
			WaveMotes.LOGGER.info("[WaveChat] old jar locked ({}), deleting it on the next start", e.toString());
		}
		return noteForLater(note(), current);
	}

	/**
	 * The file the running WaveChat came from, or null when Fabric cannot say: a mod nested in another
	 * jar has no path of its own and {@code getPaths()} throws instead of returning nothing.
	 */
	static Path runningJar() {
		try {
			return FabricLoader.getInstance().getModContainer(WaveMotes.MOD_ID)
					.flatMap(c -> c.getOrigin().getPaths().stream().findFirst())
					.orElse(null);
		} catch (RuntimeException e) {
			return null;
		}
	}

	/** Remembers the jar that could not be deleted, so the next start does it. */
	public static boolean noteForLater(Path note, Path jar) {
		try {
			Files.createDirectories(note.getParent());
			Files.writeString(note, jar.getFileName().toString(), StandardCharsets.UTF_8);
			return true;
		} catch (Exception e) {
			WaveMotes.LOGGER.warn("[WaveChat] could not note {}: {}", jar.getFileName(), e.toString());
			return false;
		}
	}

	/**
	 * Deletes the jar the last update could not. Fabric starts the newest of two WaveChats, so by now
	 * the old one is not in use. The note only holds a file name, and it is checked again: it has to be
	 * in {@code mods/}, be this mod, and be older than what is running. If it is still locked the note
	 * stays for the next start.
	 *
	 * @return true if it deleted a jar
	 */
	public static boolean deleteNoted(Path note, Path mods, String running) {
		if (!Files.isRegularFile(note)) {
			return false;
		}
		try {
			String name = Files.readString(note, StandardCharsets.UTF_8).strip();
			Path jar = mods.resolve(name);
			String lower = name.toLowerCase(Locale.ROOT);
			boolean plain = !name.isEmpty() && !name.contains("/") && !name.contains("\\")
					&& lower.endsWith(".jar");
			String[] mod = plain && Files.isRegularFile(jar) ? readMod(jar) : null;
			boolean delete = mod != null && IDS.contains(mod[0]) && VersionCheck.compare(mod[1], running) < 0;
			if (delete) {
				Files.delete(jar);
				WaveMotes.LOGGER.info("[WaveChat] old jar deleted: {}", name);
			}
			Files.deleteIfExists(note);
			return delete;
		} catch (Exception e) {
			WaveMotes.LOGGER.warn("[WaveChat] could not delete the old jar yet: {}", e.toString());
			return false;
		}
	}

	private static Path note() {
		return WaveChatPaths.root().resolve("old-jar.txt");
	}

	/**
	 * Deletes the {@code *.jar.disabled} in {@code mods/} that are this mod at the running version or
	 * older. A newer one is left alone (someone went back on purpose), and so is anything that is not
	 * this mod, or is named another way ({@code .disabled-por-x} and such are hand-made backups).
	 *
	 * @return how many it deleted
	 */
	static int sweep() {
		Path mods = FabricLoader.getInstance().getGameDir().resolve("mods");
		if (!Files.isDirectory(mods)) {
			return 0;
		}
		String running = VersionCheck.installed();
		int deleted = deleteNoted(note(), mods, running) ? 1 : 0;
		try (Stream<Path> files = Files.list(mods)) {
			for (Path file : files.toList()) {
				String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
				if (!name.endsWith(".jar.disabled") || PREFIXES.stream().noneMatch(name::startsWith)
						|| !Files.isRegularFile(file)) {
					continue;
				}
				String[] mod = readMod(file);
				if (mod == null || !IDS.contains(mod[0]) || VersionCheck.compare(mod[1], running) > 0) {
					continue;
				}
				try {
					Files.delete(file);
					deleted++;
					WaveMotes.LOGGER.info("[WaveChat] deleted a jar left by an earlier update: {}", file.getFileName());
				} catch (Exception e) {
					WaveMotes.LOGGER.warn("[WaveChat] could not delete {}: {}", file.getFileName(), e.toString());
				}
			}
		} catch (Exception e) {
			WaveMotes.LOGGER.warn("[WaveChat] could not look for old jars: {}", e.toString());
		}
		return deleted;
	}

	/** {id, version} from the jar's fabric.mod.json, or null if it is not a Fabric mod. */
	private static String[] readMod(Path jar) {
		try (ZipFile zip = new ZipFile(jar.toFile())) {
			ZipEntry entry = zip.getEntry("fabric.mod.json");
			if (entry == null) {
				return null;
			}
			try (var reader = new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8)) {
				JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();
				return new String[] {json.get("id").getAsString(), json.get("version").getAsString()};
			}
		} catch (Exception e) {
			return null;
		}
	}
}
