package xyz.w4ve.wavemotes.client.upload;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;

import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWDropCallback;
import org.lwjgl.glfw.GLFWDropCallbackI;

import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.WaveMotesConfig;

import java.nio.file.Path;

/**
 * Dragging an image onto the game window to send it to chat.
 *
 * <p>GLFW allows a single "file drop" callback per window, and Minecraft already
 * uses its own (worlds, resource packs). That is why we keep the previous one and
 * hand it whatever is not for us: overriding it would break dragging packs onto
 * the resources screen, which is worse than not having this feature.
 *
 * <p>We only take the file if chat is open. That way dragging something onto any
 * other screen still does what it always did, and no image is sent by accident
 * just for dropping it on the game.
 */
public final class DropTarget {
	private DropTarget() {}

	private static GLFWDropCallbackI previous;
	private static boolean installed;

	public static void install() {
		if (installed) {
			return;
		}
		installed = true;
		try {
			long window = Minecraft.getInstance().getWindow().getWindow();
			var old = GLFW.glfwSetDropCallback(window, DropTarget::onDrop);
			previous = old;
			WaveMotes.LOGGER.info("[WaveChat] drag images into chat: active");
		} catch (Throwable e) {
			WaveMotes.LOGGER.warn("[WaveChat] could not hook the drag handler: {}", e.toString());
		}
	}

	private static void onDrop(long window, int count, long names) {
		if (!take(count, names)) {
			// It was not for us: let whoever was there before handle it.
			if (previous != null) {
				previous.invoke(window, count, names);
			}
		}
	}

	/** True if we kept the file (chat was open and it was an image). */
	private static boolean take(int count, long names) {
		try {
			Minecraft mc = Minecraft.getInstance();
			if (!WaveMotesConfig.get().uploadEnabled || !(mc.screen instanceof ChatScreen)) {
				return false;
			}
			for (int i = 0; i < count; i++) {
				String raw = GLFWDropCallback.getName(names, i);
				if (raw == null) {
					continue;
				}
				// One at a time: dropping a whole folder should not flood chat.
				if (ImageSources.sendFile(Path.of(raw))) {
					return true;
				}
			}
		} catch (Throwable e) {
			WaveMotes.LOGGER.warn("[WaveChat] drag failed: {}", e.toString());
		}
		return false;
	}
}
