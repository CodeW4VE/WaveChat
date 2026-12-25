package xyz.w4ve.wavemotes.client.upload;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.WaveChatScreen;
import xyz.w4ve.wavemotes.client.WaveHttp;
import xyz.w4ve.wavemotes.client.media.ChatMediaRenderer;
import xyz.w4ve.wavemotes.client.media.MediaAsset;
import xyz.w4ve.wavemotes.client.media.MediaStore;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * The server album: screenshots people sent from the game so they stay (Hugo, 17-dic: "a photo
 * album for the server, upload an in-game screenshot to a shared folder and keep stuff there").
 *
 * <p>Thumbnails come from the backend (480 px JPEG) through {@link MediaStore}, cached on disk
 * like chat images. Open shows the full picture in the browser; Save copies it into your own
 * {@code screenshots/}; Delete is there only on your own photos (or for the album's admins).
 */
public class AlbumScreen extends Screen implements WaveChatScreen {
	private static final int TOP = 34;
	private static final int SIDE = 14;
	private static final int GAP = 8;
	private static final int ACTION_H = 20;
	private static final int CARD_W = 200;
	private static final String[] ACTION_KEYS = {
			"wavechat.album.open_action", "wavechat.album.save_action", "wavechat.album.delete_action"
	};

	private final Screen parent;
	private final List<UploadService.AlbumPhoto> photos = new ArrayList<>();
	private final List<Card> cards = new ArrayList<>();
	private String base = "";
	private boolean more;
	private boolean loading;
	private String error;
	private double scroll;
	private double maxScroll;

	public AlbumScreen(Screen parent) {
		super(Component.translatable("screen.wavechat.album"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		if (photos.isEmpty() && !loading && error == null) {
			load(0);
		}
	}

	private void load(long before) {
		loading = true;
		UploadService.albumList(before).whenComplete((page, failure) -> Minecraft.getInstance().execute(() -> {
			loading = false;
			if (failure != null) {
				Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
				error = cause.getMessage() == null ? cause.toString() : cause.getMessage();
				return;
			}
			error = page.base().isEmpty() ? Component.translatable("wavechat.album.unsupported").getString() : null;
			base = page.base();
			more = page.more();
			if (before == 0) {
				photos.clear();
			}
			photos.addAll(page.photos());
		}));
	}

	private MediaStore.Source source() {
		return new MediaStore.Source(base, "album", 512);
	}

	@Override
	public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		graphics.fill(0, 0, width, height, 0xFF111111);
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		renderBackground(graphics, mouseX, mouseY, delta);
		graphics.fill(0, 0, width, 30, 0xFF242424);
		drawButton(graphics, 8, 7, 24, 18, "‹", inside(mouseX, mouseY, 8, 7, 24, 18));
		graphics.drawString(font, title, 42, 11, 0xFFE8E8E8, false);
		drawButton(graphics, width - 32, 7, 24, 18, "⟳", inside(mouseX, mouseY, width - 32, 7, 24, 18));
		if (inside(mouseX, mouseY, width - 32, 7, 24, 18)) {
			setTooltipForNextRenderPass(Component.translatable("wavechat.album.refresh"));
		}
		renderGrid(graphics, mouseX, mouseY);
	}

	private void renderGrid(GuiGraphics graphics, int mouseX, int mouseY) {
		cards.clear();
		if (photos.isEmpty()) {
			Component text = loading ? Component.translatable("wavechat.album.loading")
					: error != null ? Component.literal(error)
					: Component.translatable("wavechat.album.empty");
			graphics.drawCenteredString(font, text, width / 2, height / 2, error != null ? 0xFFFF8080 : 0xFF888888);
			maxScroll = 0;
			return;
		}
		int available = width - SIDE * 2;
		int columns = Math.max(1, (available + GAP) / (CARD_W + GAP));
		int cardW = (available - (columns - 1) * GAP) / columns;
		int cardH = Math.max(60, Math.round(cardW * 9.0F / 16.0F));
		int rowH = cardH + 12 + GAP;
		int y = TOP + 6 - (int) scroll;
		graphics.enableScissor(0, TOP, width, height);
		for (int i = 0; i < photos.size(); i++) {
			int column = i % columns;
			int x = SIDE + column * (cardW + GAP);
			int cy = y + (i / columns) * rowH;
			if (cy + rowH >= TOP && cy < height) {
				UploadService.AlbumPhoto photo = photos.get(i);
				renderCard(graphics, photo, x, cy, cardW, cardH, mouseX, mouseY);
				cards.add(new Card(photo, x, cy, cardW, cardH));
			}
		}
		int bottom = y + ((photos.size() + columns - 1) / columns) * rowH + (int) scroll;
		if (more || loading) {
			Component label = Component.translatable(loading ? "wavechat.album.loading" : "wavechat.album.more");
			int ly = bottom - (int) scroll;
			graphics.drawCenteredString(font, label, width / 2, ly + 4, 0xFF9AC8FF);
			bottom += 20;
			// Reaching the end asks for the next page by itself.
			if (more && !loading && ly < height) {
				load(photos.get(photos.size() - 1).id());
			}
		}
		graphics.disableScissor();
		maxScroll = Math.max(0, bottom - height + 10);
		scroll = Math.max(0, Math.min(maxScroll, scroll));
	}

	private void renderCard(GuiGraphics graphics, UploadService.AlbumPhoto photo, int x, int y, int w, int h,
			int mouseX, int mouseY) {
		boolean hover = inside(mouseX, mouseY, x, y, w, h);
		graphics.fill(x - 1, y - 1, x + w + 1, y + h + 1, hover ? 0xFFE8E8E8 : 0xFF454545);
		graphics.fill(x, y, x + w, y + h, 0xFF0A0A0A);
		MediaStore.Entry entry = MediaStore.get(photo.thumb(), source());
		MediaAsset asset = entry.asset();
		if (asset != null) {
			float scale = Math.min(w / (float) asset.frameWidth(), h / (float) asset.frameHeight());
			int imageW = Math.max(1, Math.round(asset.frameWidth() * scale));
			int imageH = Math.max(1, Math.round(asset.frameHeight() * scale));
			asset.setBlur(scale < 1.0F);
			ChatMediaRenderer.drawWhole(graphics, asset, x + (w - imageW) / 2, y + (h - imageH) / 2, imageW, imageH, 1.0F);
		} else if (entry.state() == MediaStore.Entry.State.ERROR) {
			graphics.drawCenteredString(font, "×", x + w / 2, y + h / 2 - 4, 0xFF884444);
		}
		String line = photo.by() + " · " + date(photo.created());
		graphics.drawString(font, font.plainSubstrByWidth(line, w), x, y + h + 3, 0xFFB8B8B8, false);
		if (hover && !photo.caption().isBlank()) {
			setTooltipForNextRenderPass(Component.literal(photo.caption()));
		}
		if (hover) {
			renderActions(graphics, photo, x, y, w, h, mouseX, mouseY);
		}
	}

	private int actionCount(UploadService.AlbumPhoto photo) {
		return photo.canDelete() ? 3 : 2;
	}

	private void renderActions(GuiGraphics graphics, UploadService.AlbumPhoto photo, int x, int y, int w, int h,
			int mouseX, int mouseY) {
		graphics.fill(x, y + h - ACTION_H, x + w, y + h, 0xD8080808);
		int count = actionCount(photo);
		int buttonW = w / count;
		for (int i = 0; i < count; i++) {
			int bx = x + i * buttonW;
			boolean over = inside(mouseX, mouseY, bx, y + h - ACTION_H, buttonW, ACTION_H);
			boolean armed = i == 2 && ShotDelete.isArmed("album:" + photo.id());
			if (armed || over) {
				graphics.fill(bx, y + h - ACTION_H, bx + buttonW, y + h, armed ? 0xFFB03030 : 0xFF505050);
			}
			if (i == 2) {
				ShotDelete.drawIcon(graphics, bx + buttonW / 2, y + h - 10, 0xFFFFFFFF);
			} else {
				graphics.drawCenteredString(font, i == 0 ? "↗" : "↓", bx + buttonW / 2, y + h - 14, 0xFFFFFFFF);
			}
			if (over) {
				setTooltipForNextRenderPass(Component.translatable(armed ? "wavechat.album.delete_confirm" : ACTION_KEYS[i]));
			}
		}
	}

	private static String date(long millis) {
		if (millis <= 0) {
			return "";
		}
		LocalDate day = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate();
		LocalDate today = LocalDate.now();
		if (day.equals(today)) {
			return Component.translatable("wavechat.gallery.today").getString();
		}
		if (day.equals(today.minusDays(1))) {
			return Component.translatable("wavechat.gallery.yesterday").getString();
		}
		return day.toString();
	}

	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		if (button != 0) {
			return super.mouseClicked(mouseX, mouseY, button);
		}
		if (inside(mouseX, mouseY, 8, 7, 24, 18)) {
			onClose();
			return true;
		}
		if (inside(mouseX, mouseY, width - 32, 7, 24, 18)) {
			if (!loading) {
				error = null;
				scroll = 0;
				load(0);
			}
			return true;
		}
		for (Card card : cards) {
			if (!inside(mouseX, mouseY, card.x, card.y + card.h - ACTION_H, card.w, ACTION_H)) {
				continue;
			}
			int count = actionCount(card.photo);
			int action = Math.min(count - 1, (int) ((mouseX - card.x) / (card.w / (double) count)));
			if (action != 2) {
				ShotDelete.disarm();
			}
			switch (action) {
				case 0 -> open(card.photo);
				case 1 -> save(card.photo);
				case 2 -> {
					if (ShotDelete.confirm("album:" + card.photo.id())) {
						delete(card.photo);
					}
				}
				default -> { }
			}
			return true;
		}
		return super.mouseClicked(mouseX, mouseY, button);
	}

	private void open(UploadService.AlbumPhoto photo) {
		String url = MediaStore.urlOf(photo.file(), source());
		if (url != null) {
			Util.getPlatform().openUri(url);
		}
	}

	/** Copies the full picture into your own screenshots/, under album-<name>. */
	private void save(UploadService.AlbumPhoto photo) {
		String url = MediaStore.urlOf(photo.file(), source());
		if (url == null) {
			return;
		}
		Path target = Minecraft.getInstance().gameDirectory.toPath().resolve("screenshots").resolve("album-" + photo.file());
		java.util.concurrent.CompletableFuture.runAsync(() -> {
			try {
				HttpRequest request = HttpRequest.newBuilder(URI.create(url))
						.header("User-Agent", "WaveChat/" + WaveMotes.MOD_ID)
						.timeout(Duration.ofSeconds(60))
						.GET()
						.build();
				HttpResponse<byte[]> response = WaveHttp.send(request, HttpResponse.BodyHandlers.ofByteArray());
				if (response.statusCode() != 200) {
					throw new IllegalStateException("HTTP " + response.statusCode());
				}
				Files.createDirectories(target.getParent());
				Files.write(target, response.body());
				chat(Component.translatable("wavechat.album.saved", target.getFileName().toString()));
			} catch (Exception e) {
				chat(Component.translatable("wavechat.album.failed", e.getMessage() == null ? e.toString() : e.getMessage()));
			}
		});
	}

	private void delete(UploadService.AlbumPhoto photo) {
		UploadService.albumDelete(photo.id()).whenComplete((status, failure) -> Minecraft.getInstance().execute(() -> {
			if (failure != null) {
				Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
				chat(Component.translatable("wavechat.album.failed", cause.getMessage() == null ? cause.toString() : cause.getMessage()));
				return;
			}
			photos.removeIf(p -> p.id() == photo.id());
		}));
	}

	private static void chat(Component line) {
		Minecraft mc = Minecraft.getInstance();
		mc.execute(() -> {
			if (mc.gui != null) {
				mc.gui.getChat().addMessage(line);
			}
		});
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (mouseY >= TOP) {
			scroll = Math.max(0, Math.min(maxScroll, scroll - scrollY * 36.0));
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	private void drawButton(GuiGraphics graphics, int x, int y, int w, int h, String label, boolean hover) {
		graphics.fill(x, y, x + w, y + h, 0xFF090909);
		graphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, hover ? 0xFF656565 : 0xFF383838);
		graphics.drawCenteredString(font, label, x + w / 2, y + (h - 8) / 2, 0xFFFFFFFF);
	}

	private static boolean inside(double mx, double my, int x, int y, int w, int h) {
		return mx >= x && mx < x + w && my >= y && my < y + h;
	}

	@Override
	public void onClose() {
		minecraft.setScreen(parent);
	}

	private record Card(UploadService.AlbumPhoto photo, int x, int y, int w, int h) {}
}
