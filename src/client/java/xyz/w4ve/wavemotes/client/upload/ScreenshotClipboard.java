package xyz.w4ve.wavemotes.client.upload;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import xyz.w4ve.wavemotes.WaveMotes;

import java.awt.Image;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;

import javax.imageio.ImageIO;

/** Copies the real image, not the path, so it can be pasted outside Minecraft. */
public final class ScreenshotClipboard {
	private ScreenshotClipboard() {}

	public static void copy(Path path) {
		Thread thread = new Thread(() -> {
			try {
				byte[] bytes=java.nio.file.Files.readAllBytes(path);
                if(path.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".png")&&WaylandClipboard.copy(bytes)){feedback("wavechat.shot.copied");return;}
                if(Boolean.getBoolean("java.awt.headless"))System.setProperty("java.awt.headless","false");
				BufferedImage image = ImageIO.read(path.toFile());
				if (image == null) {
					throw new IOException("unknown image format");
				}
				Toolkit.getDefaultToolkit().getSystemClipboard()
						.setContents(new ImageTransferable(image), null);
				feedback("wavechat.shot.copied");
			} catch (Throwable e) {
				WaveMotes.LOGGER.warn("[WaveChat] could not copy the screenshot: {}", e.toString());
				feedback("wavechat.shot.copy_failed");
			}
		}, "WaveChat-Shot-Copy");
		thread.setDaemon(true);
		thread.start();
	}

	private static void feedback(String key) {
		Minecraft client = Minecraft.getInstance();
		client.execute(() -> client.gui.getChat().addMessage(Component.translatable(key)));
	}

	private record ImageTransferable(Image image) implements Transferable {
		@Override
		public DataFlavor[] getTransferDataFlavors() {
			return new DataFlavor[]{DataFlavor.imageFlavor};
		}

		@Override
		public boolean isDataFlavorSupported(DataFlavor flavor) {
			return DataFlavor.imageFlavor.equals(flavor);
		}

		@Override
		public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
			if (!isDataFlavorSupported(flavor)) {
				throw new UnsupportedFlavorException(flavor);
			}
			return image;
		}
	}
}
