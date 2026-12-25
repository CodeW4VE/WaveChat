package xyz.w4ve.wavemotes.client.upload;

import net.minecraft.client.gui.GuiGraphics;

import xyz.w4ve.wavemotes.WaveMotes;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Set;

/**
 * Deleting screenshots for real, from disk (Hugo, 17-dic: "a button to delete a screenshot, I
 * take them by accident and have a ton of crap ones").
 *
 * <p>Always in two steps: the first click arms it (the button turns red and says so), the second
 * one within {@link #ARMED_MS} deletes. Nothing goes to a recycle bin: Minecraft has none and
 * a folder of "deleted" screenshots would not free the space they asked for.
 */
public final class ShotDelete {
	static final long ARMED_MS = 3000L;

	private static Object armed;
	private static long armedAt;

	private ShotDelete() {}

	/**
	 * First call for {@code what} arms it and returns false; a second call for the same thing
	 * within three seconds returns true (go ahead). Anything else disarms.
	 */
	static boolean confirm(Object what) {
		long now = System.currentTimeMillis();
		if (what.equals(armed) && now - armedAt <= ARMED_MS) {
			armed = null;
			return true;
		}
		armed = what;
		armedAt = now;
		return false;
	}

	/** Whether {@code what} is waiting for its second click. */
	static boolean isArmed(Object what) {
		return what.equals(armed) && System.currentTimeMillis() - armedAt <= ARMED_MS;
	}

	static void disarm() {
		armed = null;
	}

	/** Deletes these screenshots and forgets them everywhere. Returns how many went. */
	static int delete(Collection<Path> paths) {
		int gone = 0;
		for (Path path : Set.copyOf(paths)) {
			try {
				Files.deleteIfExists(path);
				gone++;
			} catch (Exception e) {
				WaveMotes.LOGGER.warn("[WaveChat] could not delete screenshot {}: {}", path.getFileName(), e.toString());
				continue;
			}
			ScreenshotLibrary.forget(path);
			ScreenshotShelf.forget(path);
		}
		return gone;
	}

	/** Ctrl or Shift held: the gallery adds to the selection instead of replacing it. */
	static boolean addingToSelection() {
		long window = net.minecraft.client.Minecraft.getInstance().getWindow().getWindow();
		for (int key : new int[] {org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_CONTROL, org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_CONTROL,
				org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_SHIFT, org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_SHIFT,
				org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_SUPER, org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_SUPER}) {
			if (org.lwjgl.glfw.GLFW.glfwGetKey(window, key) == org.lwjgl.glfw.GLFW.GLFW_PRESS) {
				return true;
			}
		}
		return false;
	}

	/**
	 * A small trash can drawn with fills (9 x 9), centred on {@code cx, cy}: no font in every
	 * Minecraft version has the 🗑 glyph.
	 */
	static void drawIcon(GuiGraphics graphics, int cx, int cy, int color) {
		int x = cx - 4;
		int y = cy - 4;
		graphics.fill(x + 3, y, x + 6, y + 1, color);          // handle
		graphics.fill(x, y + 1, x + 9, y + 2, color);          // lid
		graphics.fill(x + 1, y + 3, x + 8, y + 4, color);      // rim
		graphics.fill(x + 1, y + 3, x + 2, y + 9, color);      // left side
		graphics.fill(x + 7, y + 3, x + 8, y + 9, color);      // right side
		graphics.fill(x + 1, y + 8, x + 8, y + 9, color);      // bottom
		graphics.fill(x + 3, y + 4, x + 4, y + 8, color);      // ribs
		graphics.fill(x + 5, y + 4, x + 6, y + 8, color);
	}
}
