package xyz.w4ve.wavemotes.client.upload;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.WaveMotesConfig;
import xyz.w4ve.wavemotes.client.media.ChatMediaRenderer;
import xyz.w4ve.wavemotes.client.media.DecodedMedia;
import xyz.w4ve.wavemotes.client.media.MediaAsset;
import xyz.w4ve.wavemotes.client.media.MediaDecoder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;

/** Interactive shelf of the latest screenshots inside the pause menu. */
public final class ScreenshotShelf {
	private static final int MAX_SHOTS = 3;
	private static final int CARD_W = 160;
	private static final int CARD_H = 90;
	private static final int GAP = 6;
	private static final int ACTION_H = 20;
	private static final int HEADER_W = 72;
	private static final int HEADER_H = 18;
	/** Side of the discard button, top right of each card. */
	private static final int CLOSE = 11;
	private static final String[] ICONS = {"S", "C", "★", "E", "A", ""};
	private static final String[] TOOLTIP_KEYS = {
			"wavechat.shot.send_action", "wavechat.shot.copy_action",
			"wavechat.shot.favorite_action", "wavechat.shot.edit_action",
			"wavechat.shot.album_action", "wavechat.shot.delete_action"
	};
	/** Index of the delete action (drawn as a trash can, see {@link ShotDelete}). */
	private static final int DELETE = 5;

	private static final Deque<Shot> SHOTS = new ArrayDeque<>();

	private ScreenshotShelf() {}

	public static void init() {
		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
			// Escape and chat both have a free cursor: in both the shelf can take
			// clicks. During normal play the mouse is captured and the toast is what is left.
			if (!(screen instanceof PauseScreen) && !(screen instanceof ChatScreen)) {
				return;
			}
			ScreenEvents.afterRender(screen).register(ScreenshotShelf::render);
			ScreenMouseEvents.allowMouseClick(screen).register(
					(s, mouseX, mouseY, button) -> !click(s, mouseX, mouseY, button));
		});
	}

	/** Called on the client thread as soon as F2 finishes. */
	public static void add(Path path) {
		if (!Files.isRegularFile(path)) {
			return;
		}
		Shot duplicate = null;
		for (Shot existing : SHOTS) {
			if (existing.path.equals(path)) {
				duplicate = existing;
				break;
			}
		}
		if (duplicate != null) {
			SHOTS.remove(duplicate);
			duplicate.close();
		}
		Shot shot = new Shot(path);
		SHOTS.addFirst(shot);
		shot.decode();
		while (SHOTS.size() > MAX_SHOTS) {
			SHOTS.removeLast().close();
		}
	}

	/** The file was deleted (from here or from the gallery): its card goes too. */
	static void forget(Path path) {
		Shot gone = null;
		for (Shot shot : SHOTS) {
			if (shot.path.equals(path)) {
				gone = shot;
				break;
			}
		}
		if (gone != null) {
			SHOTS.remove(gone);
			gone.close();
		}
	}

	/**
	 * The shelf cannot live off the global screenshot setting alone: those are three
	 * 160x90 cards and with a large GUI they cover half the chat. It is checked every
	 * frame (and not when the events are registered) so that changing the setting
	 * shows without reopening the screen.
	 */
	private static boolean visibleOn(Screen screen) {
		WaveMotesConfig cfg = WaveMotesConfig.get();
		if (!cfg.screenshotUiEnabled() || "off".equals(cfg.shelfMode)) {
			return false;
		}
		return !("pause".equals(cfg.shelfMode) && screen instanceof ChatScreen);
	}

	private static void render(Screen screen, GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		if (!visibleOn(screen)) {
			return;
		}
		int headerX = screen.width - HEADER_W - 6;
		boolean headerHover = inside(mouseX, mouseY, headerX, 8, HEADER_W, HEADER_H);
		graphics.fill(headerX, 8, headerX + HEADER_W, 8 + HEADER_H, 0xFF080808);
		graphics.fill(headerX + 1, 9, headerX + HEADER_W - 1, 8 + HEADER_H - 1,
				headerHover ? 0xFF565656 : 0xFF303030);
		graphics.drawCenteredString(Minecraft.getInstance().font,
				Component.translatable("screen.wavechat.shots"),
				headerX + HEADER_W / 2, 13, 0xFFFFFFFF);
		int x = screen.width - CARD_W - 6;
		int y = 32;
		for (Shot shot : SHOTS) {
			shot.uploadIfReady();
			boolean hovered = inside(mouseX, mouseY, x, y, CARD_W, CARD_H);
			graphics.fill(x - 1, y - 1, x + CARD_W + 1, y + CARD_H + 1,
					hovered ? 0xFFE0E0E0 : 0xFF656565);
			graphics.fill(x, y, x + CARD_W, y + CARD_H, 0xFF101010);
			if (shot.asset != null) {
				float scale = Math.min(CARD_W / (float) shot.asset.frameWidth(),
						CARD_H / (float) shot.asset.frameHeight());
				int w = Math.max(1, Math.round(shot.asset.frameWidth() * scale));
				int h = Math.max(1, Math.round(shot.asset.frameHeight() * scale));
				shot.asset.setBlur(scale < 1.0F);
				ChatMediaRenderer.drawWhole(graphics, shot.asset,
						x + (CARD_W - w) / 2, y + (CARD_H - h) / 2, w, h, 1.0F);
			}
			if (hovered) {
				renderActions(screen, graphics, shot, x, y, mouseX, mouseY);
				renderClose(screen, graphics, x, y, mouseX, mouseY);
			}
			y += CARD_H + GAP;
		}
	}

	private static void renderActions(Screen screen, GuiGraphics graphics, Shot shot,
			int x, int y, int mouseX, int mouseY) {
		graphics.fill(x, y + CARD_H - ACTION_H, x + CARD_W, y + CARD_H, 0xCC080808);
		int buttonW = CARD_W / ICONS.length;
		for (int i = 0; i < ICONS.length; i++) {
			int bx = x + i * buttonW;
			boolean over = inside(mouseX, mouseY, bx, y + CARD_H - ACTION_H, buttonW, ACTION_H);
			if (i == DELETE) {
				boolean armed = ShotDelete.isArmed(shot.path);
				if (armed || over) {
					graphics.fill(bx, y + CARD_H - ACTION_H, bx + buttonW, y + CARD_H, armed ? 0xFFB03030 : 0xFF4B4B4B);
				}
				ShotDelete.drawIcon(graphics, bx + buttonW / 2, y + CARD_H - 10, 0xFFFFFFFF);
				if (over) {
					screen.setTooltipForNextRenderPass(Component.translatable(
							armed ? "wavechat.shot.delete_confirm" : TOOLTIP_KEYS[i]));
				}
				continue;
			}
			if (over) {
				graphics.fill(bx, y + CARD_H - ACTION_H, bx + buttonW, y + CARD_H, 0xFF4B4B4B);
			}
			String icon = (i == 2 && !ScreenshotLibrary.isFavorite(shot.path)) ? "☆" : ICONS[i];
			int color = (i == 2 && ScreenshotLibrary.isFavorite(shot.path)) ? 0xFFFFD34E : 0xFFFFFFFF;
			graphics.drawCenteredString(Minecraft.getInstance().font, icon,
					bx + buttonW / 2, y + CARD_H - 14, color);
			if (over) {
				screen.setTooltipForNextRenderPass(Component.translatable(TOOLTIP_KEYS[i]));
			}
		}
	}

	/**
	 * The discard X. It goes in the top corner because the four actions already
	 * take up the bottom strip, and only with the mouse over it, same as them:
	 * drawing it always would be a permanent stain on the thumbnail.
	 */
	private static void renderClose(Screen screen, GuiGraphics graphics,
			int x, int y, int mouseX, int mouseY) {
		int cx = x + CARD_W - CLOSE - 1;
		int cy = y + 1;
		boolean over = inside(mouseX, mouseY, cx, cy, CLOSE, CLOSE);
		graphics.fill(cx, cy, cx + CLOSE, cy + CLOSE, over ? 0xFFB03030 : 0xCC080808);
		graphics.drawCenteredString(Minecraft.getInstance().font, "x",
				cx + CLOSE / 2, cy + 2, 0xFFFFFFFF);
		if (over) {
			screen.setTooltipForNextRenderPass(Component.translatable("wavechat.shot.dismiss_action"));
		}
	}

	private static boolean click(Screen screen, double mouseX, double mouseY, int button) {
		if (button != 0 || !visibleOn(screen)) {
			return false;
		}
		int headerX = screen.width - HEADER_W - 6;
		if (inside(mouseX, mouseY, headerX, 8, HEADER_W, HEADER_H)) {
			Minecraft.getInstance().setScreen(new ScreenshotPicker(screen));
			return true;
		}
		int x = screen.width - CARD_W - 6;
		int y = 32;
		Shot dismissed = null;
		for (Shot shot : SHOTS) {
			if (inside(mouseX, mouseY, x + CARD_W - CLOSE - 1, y + 1, CLOSE, CLOSE)) {
				// It is removed from the shelf, NOT from disk: the screenshot is still in
				// screenshots/ and in the Pictures gallery.
				dismissed = shot;
				break;
			}
			if (inside(mouseX, mouseY, x, y + CARD_H - ACTION_H, CARD_W, ACTION_H)) {
				int action = Math.min(ICONS.length - 1,
						(int) ((mouseX - x) / (CARD_W / (double) ICONS.length)));
				if (action != DELETE) {
					ShotDelete.disarm();
				}
				switch (action) {
					case DELETE -> {
						// Two clicks: the first one only turns the button red.
						if (ShotDelete.confirm(shot.path)) {
							ShotDelete.delete(java.util.List.of(shot.path));
						}
						return true;
					}
					case 0 -> ImageSources.sendFileToDiscordAsync(shot.path);
					case 1 -> ScreenshotClipboard.copy(shot.path);
					case 2 -> ScreenshotLibrary.toggleFavorite(shot.path);
					case 3 -> Minecraft.getInstance().setScreen(new ScreenshotEditorScreen(screen, shot.path));
					case 4 -> UploadService.albumAdd(shot.path, null);
					default -> { }
				}
				return true;
			}
			y += CARD_H + GAP;
		}
		// Outside the loop: touching the deque while walking it blows it up.
		if (dismissed != null) {
			SHOTS.remove(dismissed);
			dismissed.close();
			return true;
		}
		return false;
	}

	private static boolean inside(double mx, double my, int x, int y, int w, int h) {
		return mx >= x && mx < x + w && my >= y && my < y + h;
	}

	private static final class Shot {
		final Path path;
		volatile DecodedMedia decoded;
		volatile boolean failed;
		volatile boolean closed;
		MediaAsset asset;

		Shot(Path path) {
			this.path = path;
		}

		void decode() {
			Thread thread = new Thread(() -> {
				try {
					DecodedMedia result = MediaDecoder.decode(Files.readAllBytes(path), 256, 1, 1.0);
					if (closed) {
						result.close();
					} else {
						decoded = result;
					}
				} catch (Throwable e) {
					failed = true;
					WaveMotes.LOGGER.warn("[WaveChat] shelf thumbnail: {}", e.toString());
				}
			}, "WaveChat-Shot-Shelf");
			thread.setDaemon(true);
			thread.start();
		}

		void uploadIfReady() {
			DecodedMedia pending = decoded;
			if (pending == null || asset != null) {
				return;
			}
			decoded = null;
			try {
				asset = MediaAsset.upload(pending);
			} catch (Throwable e) {
				pending.close();
				failed = true;
			}
		}

		void close() {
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
}
