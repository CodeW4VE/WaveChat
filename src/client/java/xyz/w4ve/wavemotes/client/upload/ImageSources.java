package xyz.w4ve.wavemotes.client.upload;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import xyz.w4ve.wavemotes.WaveMotes;

import java.awt.Image;
import java.awt.image.BufferedImage;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import javax.imageio.ImageIO;

/**
 * Where the images that get sent come from: clipboard and loose files.
 *
 * <p>The clipboard is read with AWT because GLFW only knows about text. AWT in a
 * game is delicate: it starts its own graphics thread, it can take a good while
 * to answer and on Linux it goes as far as stealing focus from the window (the
 * game froze and minimised when pasting). That is why it is <b>never</b> asked
 * anything from the render thread, and it is only resorted to when GLFW says
 * there is no text, which is the only case where there can be a real image.
 */
public final class ImageSources {
	private ImageSources() {}

	private static final long MAX_FILE_BYTES = 16L * 1024 * 1024;

	/**
	 * Extensions the backend knows how to normalise. JPEGs come with four different
	 * names depending on who saved them (Windows and some browsers hand out
	 * {@code .jfif}), and they are all the same format: leaving one out only makes
	 * the mod say it cannot send it, when it can.
	 */
	public static final List<String> EXTS = List.of(
			".png", ".jpg", ".jpeg", ".jfif", ".jpe", ".jfi", ".gif", ".webp", ".bmp", ".tga");

	/** Pastes whatever is in the clipboard: an image, or a copied file. */
	public static void sendFromClipboard() {
		Thread t = new Thread(() -> {
			try {
				if (!tryClipboard()) {
					say("wavechat.upload.clipboard_empty");
				}
			} catch (Throwable e) {
				WaveMotes.LOGGER.warn("[WaveChat] unreadable clipboard: {}", e.toString());
				say("wavechat.upload.clipboard_failed");
			}
		}, "WaveChat-Clipboard");
		t.setDaemon(true);
		t.start();
	}

	private static boolean tryClipboard() throws Exception {
        byte[] nativePng=WaylandClipboard.read((int)MAX_FILE_BYTES);
        if(nativePng!=null){ComposeScreen.open(nativePng,"clipboard.png");return true;}
		if (WaylandClipboard.available()) {
			// A file copied in the file manager arrives as text/uri-list, which GLFW
			// does not read as text. And AWT is not asked at all on Wayland: it steals
			// focus from the game and does not see those files either.
			for (String uri : WaylandClipboard.uris()) {
				Path path = imagePath(uri);
				if (path != null && sendFile(path)) {
					return true;
				}
			}
			return false;
		}
		// Minecraft starts the JVM with java.awt.headless=true, and in headless mode
		// Toolkit.getDefaultToolkit() throws HeadlessException: pasting an image had
		// never worked, on any platform. The flag is only read the first time AWT
		// initialises, and nothing else in the game touches AWT, so turning it off
		// here (on our own thread, right before the only use) is enough.
		if (Boolean.getBoolean("java.awt.headless")) {
			System.setProperty("java.awt.headless", "false");
		}
		Clipboard cb = java.awt.Toolkit.getDefaultToolkit().getSystemClipboard();

		// 1) A real image (screenshot, "copy image" from the browser).
		if (cb.isDataFlavorAvailable(DataFlavor.imageFlavor)) {
			Object data = cb.getData(DataFlavor.imageFlavor);
			if (data instanceof Image img) {
				byte[] png = toPng(img);
				if (png != null) {
					ComposeScreen.open(png, "clipboard.png");
					return true;
				}
			}
		}
		// 2) A file copied from the explorer. Here we do honour the original format:
		// converting a GIF to PNG would leave it still.
		if (cb.isDataFlavorAvailable(DataFlavor.javaFileListFlavor)) {
			Object data = cb.getData(DataFlavor.javaFileListFlavor);
			if (data instanceof List<?> files && !files.isEmpty()) {
				for (Object f : files) {
					if (f instanceof File file && sendFile(file.toPath())) {
						return true;
					}
				}
			}
		}
		return false;
	}

	/**
	 * If that text is the path of an image that exists, it returns it. If not, null.
	 *
	 * <p>Useful for the case of copying a file in the explorer: nearly all of them
	 * also leave the path as text, so it is resolved without AWT. It accepts
	 * {@code file://} and bare paths, and one only: if you copied several, better
	 * to drag them.
	 */
	public static Path imagePath(String text) {
		String t = text.trim();
		if (t.isEmpty() || t.indexOf('\n') >= 0) {
			return null;
		}
		if (t.startsWith("file://")) {
			try {
				t = Path.of(java.net.URI.create(t)).toString();
			} catch (Exception e) {
				return null;
			}
		}
		String lower = t.toLowerCase(Locale.ROOT);
		boolean known = false;
		for (String ext : EXTS) {
			if (lower.endsWith(ext)) {
				known = true;
				break;
			}
		}
		if (!known) {
			return null;
		}
		try {
			Path p = Path.of(t);
			return Files.isRegularFile(p) ? p : null;
		} catch (Exception e) {
			return null;
		}
	}

	/** {@link #sendFile} off the render thread: it reads from disk. */
	public static void sendFileAsync(Path path) {
		Thread t = new Thread(() -> sendFile(path), "WaveChat-File");
		t.setDaemon(true);
		t.start();
	}

	/** Reads a screenshot off the render thread and opens the Discord channel picker. */
	public static void sendFileToDiscordAsync(Path path) {
		Thread t = new Thread(() -> sendFile(path, true), "WaveChat-Discord-File");
		t.setDaemon(true);
		t.start();
	}

	/** Sends a file from disk, if it looks like an image and is not enormous. */
	public static boolean sendFile(Path path) {
		return sendFile(path, false);
	}

	private static boolean sendFile(Path path, boolean discord) {
		try {
			String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
			boolean known = false;
			for (String ext : EXTS) {
				if (name.endsWith(ext)) {
					known = true;
					break;
				}
			}
			if (!known) {
				say("wavechat.upload.not_image", path.getFileName().toString());
				return false;
			}
			if (!Files.isRegularFile(path)) {
				return false;
			}
			if (Files.size(path) > MAX_FILE_BYTES) {
				say("wavechat.upload.too_big", Files.size(path) / 1024 / 1024, MAX_FILE_BYTES / 1024 / 1024);
				return false;
			}
			byte[] data = Files.readAllBytes(path);
			if (discord) {
				DiscordChannelPickerScreen.open(data, path.getFileName().toString(), path);
			} else {
				ComposeScreen.open(data, path.getFileName().toString(), path);
			}
			return true;
		} catch (Exception e) {
			WaveMotes.LOGGER.warn("[WaveChat] could not read {}: {}", path, e.toString());
			say("wavechat.upload.read_failed");
			return false;
		}
	}

	private static byte[] toPng(Image img) throws Exception {
		BufferedImage buffered;
		if (img instanceof BufferedImage bi && bi.getType() == BufferedImage.TYPE_INT_ARGB) {
			buffered = bi;
		} else {
			int w = img.getWidth(null);
			int h = img.getHeight(null);
			if (w <= 0 || h <= 0) {
				return null;
			}
			buffered = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
			var g = buffered.createGraphics();
			g.drawImage(img, 0, 0, null);
			g.dispose();
		}
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ImageIO.write(buffered, "png", out);
		return out.toByteArray();
	}

	private static void say(String key, Object... args) {
		Minecraft mc = Minecraft.getInstance();
		mc.execute(() -> {
			if (mc.gui != null) {
				mc.gui.getChat().addMessage(Component.translatable(key, args));
			}
		});
	}
}
