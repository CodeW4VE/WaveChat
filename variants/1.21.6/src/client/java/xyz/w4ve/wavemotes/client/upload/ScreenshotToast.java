package xyz.w4ve.wavemotes.client.upload;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;

import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.media.ChatMediaRenderer;
import xyz.w4ve.wavemotes.client.media.DecodedMedia;
import xyz.w4ve.wavemotes.client.media.MediaAsset;
import xyz.w4ve.wavemotes.client.media.MediaDecoder;

import java.nio.file.Files;
import java.nio.file.Path;

public class ScreenshotToast implements Toast {
	private static final int WIDTH = 160;
	private static final int HEIGHT = 108;
	private static final int IMAGE_X = 3;
	private static final int IMAGE_Y = 3;
	private static final int IMAGE_W = WIDTH - IMAGE_X * 2;
	private static final int IMAGE_H = 87;
	private static final long SHOWN_MS = 6000L;

	private final Path path;
	private final Component title = Component.translatable("wavechat.shot.toast");
	private final Component share = Component.translatable("wavechat.shot.share");

	private volatile DecodedMedia decoded;
	private volatile boolean failed;
	private volatile boolean closed;
	private MediaAsset asset;
	private Visibility wantedVisibility = Visibility.SHOW;

	public ScreenshotToast(Path path) {
		this.path = path;
		load();
	}

	private void load() {
		Thread t = new Thread(() -> {
			try {
				byte[] data = Files.readAllBytes(path);
				DecodedMedia result = MediaDecoder.decode(data, 256, 1, 1.0);
				if (closed) {
					result.close();
				} else {
					decoded = result;
				}
			} catch (Throwable e) {
				if (!closed) {
					failed = true;
				}
				WaveMotes.LOGGER.warn("[WaveChat] screenshot thumbnail: {}", e.toString());
			}
		}, "WaveChat-Shot-Thumb");
		t.setDaemon(true);
		t.start();
	}

	@Override
	public int width() {
		return WIDTH;
	}

	@Override
	public int height() {
		return HEIGHT;
	}

	@Override
	public Visibility getWantedVisibility() {
		return wantedVisibility;
	}

	/** Since 1.21.2 vanilla keeps the time and the toast only says when to leave. */
	@Override
	public void update(ToastManager toasts, long since) {
		if (closed || failed || since >= SHOWN_MS) {
			release();
			wantedVisibility = Visibility.HIDE;
		}
	}

	@Override
	public void render(GuiGraphics graphics, Font font, long since) {
		// On Escape our own shelf takes this place and does take clicks. We do not
		// draw the same screenshot twice, one on top of the other.
		if (Minecraft.getInstance().screen instanceof PauseScreen
				|| Minecraft.getInstance().screen instanceof ChatScreen) {
			return;
		}
		graphics.fill(0, 0, WIDTH, HEIGHT, 0xFF080808);
		graphics.fill(1, 1, WIDTH - 1, HEIGHT - 1, 0xFF292929);
		graphics.fill(IMAGE_X - 1, IMAGE_Y - 1,
				IMAGE_X + IMAGE_W + 1, IMAGE_Y + IMAGE_H + 1, 0xFFB8B8B8);
		graphics.fill(IMAGE_X, IMAGE_Y, IMAGE_X + IMAGE_W, IMAGE_Y + IMAGE_H, 0xFF101010);

		DecodedMedia pending = decoded;
		if (pending != null && asset == null) {
			decoded = null;
			try {
				asset = MediaAsset.upload(pending);
			} catch (Throwable e) {
				pending.close();
				failed = true;
				return;
			}
		}

		if (asset != null) {
			float scale = Math.min(IMAGE_W / (float) asset.frameWidth(),
					IMAGE_H / (float) asset.frameHeight());
			int w = Math.max(1, Math.round(asset.frameWidth() * scale));
			int h = Math.max(1, Math.round(asset.frameHeight() * scale));
			asset.setBlur(true);
			ChatMediaRenderer.drawWhole(graphics, asset,
					IMAGE_X + (IMAGE_W - w) / 2,
					IMAGE_Y + (IMAGE_H - h) / 2, w, h, 1.0F);
		} else if (!failed) {
			int shade = ((since / 250L) & 1L) == 0L ? 0xFF242424 : 0xFF303030;
			graphics.fill(IMAGE_X + 1, IMAGE_Y + 1,
					IMAGE_X + IMAGE_W - 1, IMAGE_Y + IMAGE_H - 1, shade);
		}

		var mcFont = Minecraft.getInstance().font;
		int shareWidth = mcFont.width(share) + 12;
		int shareX = WIDTH - shareWidth - 4;
		graphics.drawString(mcFont, title, 6, 96, 0xFFE6E6E6, false);
		graphics.fill(shareX, 93, WIDTH - 4, 105, 0xFF080808);
		graphics.fill(shareX + 1, 94, WIDTH - 5, 104, 0xFF4A4A4A);
		graphics.drawString(mcFont, share, shareX + 6, 95, 0xFFFFFFFF, false);
	}

	private void release() {
		closed = true;
		if (asset != null) {
			asset.close();
			asset = null;
		}
		DecodedMedia pending = decoded;
		if (pending != null) {
			pending.close();
			decoded = null;
		}
	}
}
