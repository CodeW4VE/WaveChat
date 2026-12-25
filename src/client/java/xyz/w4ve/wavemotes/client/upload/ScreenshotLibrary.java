package xyz.w4ve.wavemotes.client.upload;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.WaveChatPaths;

import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

/** Metadatos locales de la galeria: favoritos y capturas subidas. */
public final class ScreenshotLibrary {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Type SET_TYPE = new TypeToken<Set<String>>() {}.getType();
	private static final Path FILE = WaveChatPaths.root().resolve("screenshot-library.json");
	private static Data data;

	private ScreenshotLibrary() {}

	public static synchronized boolean isFavorite(Path path) {
		load();
		return data.favorites.contains(key(path));
	}

	public static synchronized boolean isUploaded(Path path) {
		load();
		return data.uploads.contains(key(path));
	}

	/** Toggles the favourite and returns the new state. */
	public static synchronized boolean toggleFavorite(Path path) {
		load();
		String key = key(path);
		boolean favorite;
		if (data.favorites.remove(key)) {
			favorite = false;
		} else {
			data.favorites.add(key);
			favorite = true;
		}
		save();
		return favorite;
	}

	public static synchronized void markUploaded(Path path) {
		load();
		if (data.uploads.add(key(path))) {
			save();
		}
	}

	/** The screenshot was deleted: its favourite and upload marks go with it. */
	public static synchronized void forget(Path path) {
		load();
		String key = key(path);
		boolean changed = data.favorites.remove(key);
		changed |= data.uploads.remove(key);
		if (changed) {
			save();
		}
	}

	private static void load() {
		if (data != null) {
			return;
		}
		data = new Data();
		try {
			if (!Files.isRegularFile(FILE)) {
				migrateOldFavorites();
				return;
			}
			try (Reader reader = Files.newBufferedReader(FILE, StandardCharsets.UTF_8)) {
				Data loaded = GSON.fromJson(reader, Data.class);
				if (loaded != null) {
					data = loaded;
				}
			}
		} catch (Exception e) {
			WaveMotes.LOGGER.warn("[WaveChat] could not read the screenshot library: {}", e.toString());
		}
		if (data.favorites == null) {
			data.favorites = new HashSet<>();
		}
		if (data.uploads == null) {
			data.uploads = new HashSet<>();
		}
	}

	/** Migrates the first version, which only stored an array of favourites. */
	private static void migrateOldFavorites() {
		Path old = FILE.resolveSibling("screenshot-favorites.json");
		if (!Files.isRegularFile(old)) {
			return;
		}
		try (Reader reader = Files.newBufferedReader(old, StandardCharsets.UTF_8)) {
			Set<String> favorites = GSON.fromJson(reader, SET_TYPE);
			if (favorites != null) {
				data.favorites.addAll(favorites);
				save();
			}
		} catch (Exception e) {
			WaveMotes.LOGGER.warn("[WaveChat] could not migrate favourites: {}", e.toString());
		}
	}

	private static void save() {
		try {
			Files.createDirectories(FILE.getParent());
			try (Writer writer = Files.newBufferedWriter(FILE, StandardCharsets.UTF_8)) {
				GSON.toJson(data, writer);
			}
		} catch (Exception e) {
			WaveMotes.LOGGER.warn("[WaveChat] could not save the screenshot library: {}", e.toString());
		}
	}

	private static String key(Path path) {
		return path.toAbsolutePath().normalize().toString();
	}

	private static final class Data {
		Set<String> favorites = new HashSet<>();
		Set<String> uploads = new HashSet<>();
	}
}
