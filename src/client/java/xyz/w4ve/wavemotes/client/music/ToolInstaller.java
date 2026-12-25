package xyz.w4ve.wavemotes.client.music;

import net.minecraft.network.chat.Component;

import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.WaveChatPaths;
import xyz.w4ve.wavemotes.client.WaveHttp;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Fetches the tool that brings songs in, so nobody has to install anything by hand.
 *
 * <p>Adding a song needs {@code yt-dlp}, and expecting twenty people to install a
 * command line program is the same as the feature not existing. So it is offered
 * in the game, once, with a plain explanation and a button.
 *
 * <p><b>It is never done silently.</b> This downloads a program from the internet
 * and runs it on somebody's computer, which is not a thing to do behind their
 * back: it happens only after they say yes, and what gets downloaded is
 * <b>checked against the checksum published with it</b> before it is allowed to
 * run. A file that does not match is deleted rather than kept.
 */
public final class ToolInstaller {
	private ToolInstaller() {}

	private static final String RELEASE =
			"https://github.com/yt-dlp/yt-dlp/releases/latest/download/";
	private static final String SUMS = RELEASE + "SHA2-256SUMS";

	private static final AtomicBoolean RUNNING = new AtomicBoolean();
	private static volatile String progress = "";

	/** Where the tools we fetch ourselves live, away from anything the user owns. */
	public static Path toolsDir() {
		return WaveChatPaths.root().resolve("tools");
	}

	/** The file yt-dlp would have on this machine, whether or not it is there. */
	public static Path ytdlpTarget() {
		return toolsDir().resolve(assetName());
	}

	public static boolean installed() {
		return Files.isRegularFile(ytdlpTarget());
	}

	public static boolean running() {
		return RUNNING.get();
	}

	/** Last thing it did, for the bar. */
	public static String progress() {
		return progress;
	}

	/** Rough size, to say up front what is going to be downloaded. */
	public static String approximateSize() {
		return windows() ? "~17 MB" : "~30 MB";
	}

	/**
	 * Downloads and verifies yt-dlp. Runs on the calling thread, so call it from
	 * a background one.
	 */
	public static void install(Consumer<Component> status) throws Exception {
		install(toolsDir(), status);
	}

	/**
	 * Same, into a folder given by hand. Only the harness needs this: the game
	 * always installs into {@link #toolsDir()}.
	 */
	public static void install(Path dir, Consumer<Component> status) throws Exception {
		if (!RUNNING.compareAndSet(false, true)) {
			return;
		}
		try {
			Files.createDirectories(dir);
			String asset = assetName();
			status.accept(Component.translatable("wavechat.music.tool_checking"));
			String expected = expectedSum(SUMS, asset);

			Path temporary = dir.resolve(asset + ".part");
			download(RELEASE + asset, temporary, status);

			String actual = sha256(temporary);
			if (expected != null && !expected.equalsIgnoreCase(actual)) {
				Files.deleteIfExists(temporary);
				throw new IllegalStateException("what arrived does not match its checksum");
			}
			if (expected == null) {
				// Without a published checksum there is nothing to compare against, and
				// installing an unverified program is not something to do quietly.
				Files.deleteIfExists(temporary);
				throw new IllegalStateException("the checksum could not be read");
			}
			Path target = dir.resolve(asset);
			Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
			makeExecutable(target);
			LocalFetch.forget();
			WaveMotes.LOGGER.info("[WaveChat] yt-dlp installed at {}", target);
			status.accept(Component.translatable("wavechat.music.tool_ready"));
		} finally {
			RUNNING.set(false);
			progress = "";
		}
	}

	private static void download(String url, Path target, Consumer<Component> status)
			throws Exception {
		HttpRequest request = HttpRequest.newBuilder(URI.create(url))
				.header("User-Agent", "WaveChat/" + WaveMotes.MOD_ID)
				.timeout(Duration.ofMinutes(10)).GET().build();
		HttpResponse<InputStream> response = WaveHttp.sendFollowing(
				request, HttpResponse.BodyHandlers.ofInputStream());
		if (response.statusCode() != 200) {
			throw new IllegalStateException("HTTP " + response.statusCode());
		}
		long total = response.headers().firstValueAsLong("content-length").orElse(-1L);
		try (InputStream in = response.body(); OutputStream out = Files.newOutputStream(target)) {
			byte[] buffer = new byte[64 * 1024];
			long done = 0;
			int read;
			long lastSaid = 0;
			while ((read = in.read(buffer)) > 0) {
				out.write(buffer, 0, read);
				done += read;
				// Once per megabyte: often enough to look alive, rarely enough not to
				// spend the download redrawing a number.
				if (done - lastSaid > 1_048_576) {
					lastSaid = done;
					progress = total > 0
							? Math.round(done * 100.0 / total) + "%"
							: (done / 1_048_576) + " MB";
					status.accept(Component.translatable("wavechat.music.tool_downloading",
							progress));
				}
			}
		}
	}

	/** The line for our file in the published checksum list, or null. */
	private static String expectedSum(String sums, String asset) {
		try {
			HttpRequest request = HttpRequest.newBuilder(URI.create(sums))
					.header("User-Agent", "WaveChat/" + WaveMotes.MOD_ID)
					.timeout(Duration.ofMinutes(2)).GET().build();
			HttpResponse<String> response = WaveHttp.sendFollowing(
					request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
			if (response.statusCode() != 200) {
				return null;
			}
			for (String line : response.body().split("\n")) {
				String[] parts = line.trim().split("\\s+");
				if (parts.length == 2 && parts[1].equals(asset)) {
					return parts[0];
				}
			}
		} catch (Exception e) {
			WaveMotes.LOGGER.warn("[WaveChat] could not read the checksums: {}", e.toString());
		}
		return null;
	}

	private static String sha256(Path file) throws Exception {
		MessageDigest digest = MessageDigest.getInstance("SHA-256");
		try (InputStream in = Files.newInputStream(file)) {
			byte[] buffer = new byte[64 * 1024];
			int read;
			while ((read = in.read(buffer)) > 0) {
				digest.update(buffer, 0, read);
			}
		}
		return HexFormat.of().formatHex(digest.digest());
	}

	private static void makeExecutable(Path file) {
		try {
			Set<java.nio.file.attribute.PosixFilePermission> permissions =
					java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-xr-x");
			Files.setPosixFilePermissions(file, permissions);
		} catch (Exception ignored) {
			// Windows has no POSIX permissions and does not need them.
		}
	}

	// ---- ffmpeg ------------------------------------------------------------
	//
	// On a server that keeps no songs, every player turns the download into the
	// OGG the game plays on their own computer, and that takes ffmpeg. yt-dlp's
	// own builds are used: the same people, the same checksum list next to them.

	private static final String FFMPEG_RELEASE =
			"https://github.com/yt-dlp/FFmpeg-Builds/releases/download/latest/";

	public static Path ffmpegDir() {
		return toolsDir().resolve("ffmpeg");
	}

	/** Where our ffmpeg would be, whether or not it is there. */
	public static Path ffmpegTarget() {
		return ffmpegDir().resolve(windows() ? "ffmpeg.exe" : "ffmpeg");
	}

	/** The archive for this machine, or null where there is none (macOS: brew). */
	public static String ffmpegAsset() {
		String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
		boolean x64 = arch.equals("amd64") || arch.equals("x86_64");
		if (windows()) return x64 ? "ffmpeg-master-latest-win64-gpl-shared.zip" : null;
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		if (!os.contains("linux")) return null;
		if (x64) return "ffmpeg-master-latest-linux64-gpl.tar.xz";
		if (arch.equals("aarch64") || arch.equals("arm64")) return "ffmpeg-master-latest-linuxarm64-gpl.tar.xz";
		return null;
	}

	public static boolean canInstallFfmpeg() {
		return ffmpegAsset() != null;
	}

	public static String ffmpegSize() {
		return windows() ? "~93 MB" : "~65 MB";
	}

	/**
	 * Downloads ffmpeg, checks it against the published checksum and keeps only
	 * ffmpeg and ffprobe (and on Windows the libraries they load). Runs on the
	 * calling thread; usable at once, no restart needed.
	 */
	public static void installFfmpeg(Consumer<Component> status) throws Exception {
		installFfmpeg(toolsDir(), status);
	}

	/** Same, into a tools folder given by hand (the harness). */
	public static void installFfmpeg(Path tools, Consumer<Component> status) throws Exception {
		String asset = ffmpegAsset();
		if (asset == null) throw new IllegalStateException("there is no ffmpeg build for this system");
		if (!RUNNING.compareAndSet(false, true)) return;
		Path dir = tools.resolve("ffmpeg");
		Path target = dir.resolve(windows() ? "ffmpeg.exe" : "ffmpeg");
		Path archive = tools.resolve(asset + ".part");
		Path unpack = tools.resolve("ffmpeg-unpack");
		try {
			Files.createDirectories(dir);
			status.accept(Component.translatable("wavechat.music.tool_checking"));
			String expected = expectedSum(FFMPEG_RELEASE + "checksums.sha256", asset);
			if (expected == null) throw new IllegalStateException("the checksum could not be read");
			download(FFMPEG_RELEASE + asset, archive, status);
			if (!expected.equalsIgnoreCase(sha256(archive))) {
				throw new IllegalStateException("what arrived does not match its checksum");
			}
			status.accept(Component.translatable("wavechat.music.tool_unpacking"));
			if (asset.endsWith(".zip")) {
				unzipBin(archive, dir);
			} else {
				untarBin(archive, unpack, dir);
			}
			if (!Files.isRegularFile(target)) {
				throw new IllegalStateException("ffmpeg was not inside what arrived");
			}
			makeExecutable(target);
			makeExecutable(dir.resolve("ffprobe"));
			LocalFetch.forget();
			WaveMotes.LOGGER.info("[WaveChat] ffmpeg installed at {}", target);
			status.accept(Component.translatable("wavechat.music.tool_ready"));
		} finally {
			Files.deleteIfExists(archive);
			deleteTree(unpack);
			RUNNING.set(false);
			progress = "";
		}
	}

	/** Only what sits in a bin/ folder, and only by its file name: nothing lands outside {@code dir}. */
	public static void unzipBin(Path archive, Path dir) throws Exception {
		try (var zip = new java.util.zip.ZipInputStream(Files.newInputStream(archive))) {
			for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
				String name = entry.getName().replace('\\', '/');
				int slash = name.lastIndexOf('/');
				String file = name.substring(slash + 1);
				if (entry.isDirectory() || !name.contains("/bin/") || file.isEmpty()) continue;
				String lower = file.toLowerCase(Locale.ROOT);
				if (!(lower.equals("ffmpeg.exe") || lower.equals("ffprobe.exe") || lower.endsWith(".dll"))) continue;
				Files.copy(zip, dir.resolve(file), StandardCopyOption.REPLACE_EXISTING);
			}
		}
	}

	/** Java reads no .xz, but every Linux has tar that does. */
	static void untarBin(Path archive, Path unpack, Path dir) throws Exception {
		deleteTree(unpack);
		Files.createDirectories(unpack);
		Process tar = new ProcessBuilder("tar", "-xJf", archive.toString(), "-C", unpack.toString())
				.redirectErrorStream(true).start();
		String said = new String(tar.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		if (!tar.waitFor(5, java.util.concurrent.TimeUnit.MINUTES) || tar.exitValue() != 0) {
			throw new IllegalStateException("could not unpack ffmpeg: " + said.strip());
		}
		try (var walk = Files.walk(unpack)) {
			for (Path found : (Iterable<Path>) walk::iterator) {
				String file = found.getFileName().toString();
				if (Files.isRegularFile(found) && found.getParent() != null
						&& found.getParent().getFileName().toString().equals("bin")
						&& (file.equals("ffmpeg") || file.equals("ffprobe"))) {
					Files.copy(found, dir.resolve(file), StandardCopyOption.REPLACE_EXISTING);
				}
			}
		}
	}

	private static void deleteTree(Path root) {
		if (!Files.exists(root)) return;
		try (var walk = Files.walk(root)) {
			walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
				try {
					Files.deleteIfExists(path);
				} catch (Exception ignored) {
					// A leftover in our own tools folder is not worth failing over.
				}
			});
		} catch (Exception ignored) {
			// Same.
		}
	}

	/** The build for this machine. Each one is self-contained: no Python needed. */
	public static String assetName() {
		if (windows()) {
			return "yt-dlp.exe";
		}
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		if (os.contains("mac") || os.contains("darwin")) {
			return "yt-dlp_macos";
		}
		return "yt-dlp_linux";
	}

	private static boolean windows() {
		return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
	}
}
