package xyz.w4ve.wavemotes.client;

import net.fabricmc.loader.api.FabricLoader;

import xyz.w4ve.wavemotes.WaveMotes;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Persistent WaveChat paths and the one-off migration from the old versions. */
public final class WaveChatPaths {
	private WaveChatPaths() {}

	private static final Path CONFIG_DIR = FabricLoader.getInstance().getConfigDir();
	private static final Path ROOT = CONFIG_DIR.resolve("wavechat");
	private static final Path CONFIG = CONFIG_DIR.resolve("wavechat.json");
	private static final Path LEGACY_ROOT = CONFIG_DIR.resolve("wavemotes");
	private static final Path LEGACY_CONFIG = CONFIG_DIR.resolve("wavemotes.json");
	private static boolean migrated;

	public static synchronized Path root() {
		migrate();
		return ROOT;
	}

	public static synchronized Path config() {
		migrate();
		return CONFIG;
	}

	private static void migrate() {
		if (migrated) return;
		migrated = true;
		try {
			moveIfDestinationMissing(LEGACY_ROOT, ROOT);
			moveIfDestinationMissing(LEGACY_CONFIG, CONFIG);
		} catch (Exception e) {
			// Nothing is lost: if the migration is not possible, new paths are created.
			WaveMotes.LOGGER.warn("[WaveChat] could not migrate data from an earlier version: {}",
					e.toString());
		}
	}

	private static void moveIfDestinationMissing(Path oldPath, Path newPath) throws Exception {
		if (!Files.exists(oldPath) || Files.exists(newPath)) return;
		Files.createDirectories(newPath.getParent());
		try {
			Files.move(oldPath, newPath, StandardCopyOption.ATOMIC_MOVE);
		} catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
			Files.move(oldPath, newPath);
		}
	}
}
