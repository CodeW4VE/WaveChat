package xyz.w4ve.wavemotes.client.upload;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.WaveChatScreen;
import xyz.w4ve.wavemotes.client.media.ChatMediaRenderer;
import xyz.w4ve.wavemotes.client.media.DecodedMedia;
import xyz.w4ve.wavemotes.client.media.MediaAsset;
import xyz.w4ve.wavemotes.client.media.MediaDecoder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Galeria completa de capturas, inspirada en el flujo de Pictures de Essential. */
public class ScreenshotPicker extends Screen implements WaveChatScreen {
	private static final int TOP = 58;
	private static final int SIDE = 14;
	private static final int GAP = 8;
	private static final int ACTION_H = 20;
	private static final int MAX_FILES = 500;
	private static final int[] CARD_WIDTHS = {180, 230, 280};
	private static final String[] ACTION_ICONS = {"S", "C", "★", "E", "A", ""};
	private static final String[] ACTION_KEYS = {
			"wavechat.shot.send_action", "wavechat.shot.copy_action",
			"wavechat.shot.favorite_action", "wavechat.shot.edit_action",
			"wavechat.shot.album_action", "wavechat.shot.delete_action"
	};
	/** Index of the delete action, drawn as a trash can (see {@link ShotDelete}). */
	private static final int DELETE = 5;
	/** Height of the strip at the bottom that says what is selected. */
	private static final int FOOTER_H = 16;
	private static final ExecutorService THUMB_LOADER = Executors.newSingleThreadExecutor(r -> {
		Thread thread = new Thread(r, "WaveChat-Gallery-Thumbs");
		thread.setDaemon(true);
		return thread;
	});

	private final Screen parent;
	private final Path directory;
	private final List<Shot> shots = new ArrayList<>();
	private final List<Card> cards = new ArrayList<>();
	private Tab tab = Tab.ALL;
	private EditBox search;
	private int sizeIndex = 1;
	private double scroll;
	private double maxScroll;
	/** Ctrl/Shift click adds to it; Delete (twice) deletes all of it. */
	private final java.util.Set<Path> selected = new java.util.LinkedHashSet<>();

	public ScreenshotPicker(Screen parent) {
		super(Component.translatable("screen.wavechat.shots"));
		this.parent = parent;
		this.directory = Minecraft.getInstance().gameDirectory.toPath().resolve("screenshots");
	}

	@Override
	protected void init() {
		if (shots.isEmpty()) {
			loadFiles();
		}
		search = new EditBox(font, Math.max(80, width - 260), 7, 180, 18,
				Component.translatable("wavechat.gallery.search"));
		search.setHint(Component.translatable("wavechat.gallery.search"));
		search.setResponder(value -> scroll = 0);
		search.visible = false;
		addWidget(search);
	}

	private void loadFiles() {
		try {
			Files.createDirectories(directory);
			try (var stream = Files.list(directory)) {
				stream.filter(ScreenshotPicker::isImage)
						.sorted(Comparator.comparingLong(ScreenshotPicker::mtime).reversed())
						.limit(MAX_FILES)
						.forEach(path -> shots.add(new Shot(path, mtime(path))));
			}
		} catch (Exception e) {
			WaveMotes.LOGGER.warn("[WaveChat] could not list screenshots: {}", e.toString());
		}
	}

	@Override
	public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		graphics.fill(0, 0, width, height, 0xFF111111);
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		renderBackground(graphics, mouseX, mouseY, delta);
		renderHeader(graphics, mouseX, mouseY);
		renderGallery(graphics, mouseX, mouseY);
		renderFooter(graphics);
		if (search.visible) {
			search.render(graphics, mouseX, mouseY, delta);
		}
	}

	private void renderHeader(GuiGraphics graphics, int mouseX, int mouseY) {
		graphics.fill(0, 0, width, 30, 0xFF242424);
		graphics.fill(0, 30, width, TOP, 0xFF181818);
		drawButton(graphics, 8, 7, 24, 18, "‹", inside(mouseX, mouseY, 8, 7, 24, 18), true);
		graphics.drawString(font, title, 42, 11, 0xFFE8E8E8, false);

		if (!search.visible) {
			drawButton(graphics, width - 64, 7, 24, 18, "⌕",
					inside(mouseX, mouseY, width - 64, 7, 24, 18), true);
		}
		drawButton(graphics, width - 32, 7, 24, 18, "□",
				inside(mouseX, mouseY, width - 32, 7, 24, 18), true);

		int x = SIDE;
		for (Tab value : Tab.values()) {
			Component label = Component.translatable(value.key);
			int w = font.width(label) + 16;
			boolean over = inside(mouseX, mouseY, x, 35, w, 18);
			int color = tab == value ? 0xFF43A9FF : over ? 0xFFFFFFFF : 0xFFB8B8B8;
			graphics.drawCenteredString(font, label, x + w / 2, 40, color);
			if (tab == value) {
				graphics.fill(x + 5, 53, x + w - 5, 55, 0xFF269EFF);
			}
			x += w + 2;
		}
		// The server album lives in its own screen: it is the server's, not this folder's.
		Component album = Component.translatable("wavechat.gallery.album");
		int albumW = font.width(album) + 16;
		boolean albumOver = inside(mouseX, mouseY, x + 6, 35, albumW, 18);
		graphics.drawCenteredString(font, album, x + 6 + albumW / 2, 40, albumOver ? 0xFFFFFFFF : 0xFF9AC8FF);
		if (albumOver) {
			setTooltipForNextRenderPass(Component.translatable("wavechat.gallery.album_hint"));
		}

		int controlsX = width - 106;
		drawButton(graphics, controlsX, 37, 20, 16, "-",
				inside(mouseX, mouseY, controlsX, 37, 20, 16), sizeIndex > 0);
		for (int i = 0; i < CARD_WIDTHS.length; i++) {
			int color = i == sizeIndex ? 0xFF4BAEFF : 0xFF686868;
			graphics.fill(controlsX + 24 + i * 7, 42, controlsX + 29 + i * 7, 48, color);
		}
		drawButton(graphics, controlsX + 50, 37, 20, 16, "+",
				inside(mouseX, mouseY, controlsX + 50, 37, 20, 16), sizeIndex < CARD_WIDTHS.length - 1);
	}

	/** What is selected and how to delete it; red while the second Delete is awaited. */
	private void renderFooter(GuiGraphics graphics) {
		if (selected.isEmpty()) {
			return;
		}
		boolean armed = ShotDelete.isArmed(selected);
		graphics.fill(0, height - FOOTER_H, width, height, armed ? 0xF0601818 : 0xF0202020);
		Component text = armed
				? Component.translatable("wavechat.gallery.delete_confirm", selected.size())
				: Component.translatable("wavechat.gallery.selected", selected.size());
		graphics.drawCenteredString(font, text, width / 2, height - FOOTER_H + 4, armed ? 0xFFFFD0D0 : 0xFFB8B8B8);
	}

	private void renderGallery(GuiGraphics graphics, int mouseX, int mouseY) {
		cards.clear();
		List<Shot> visible = filteredShots();
		if (visible.isEmpty()) {
			graphics.drawCenteredString(font, Component.translatable(
					shots.isEmpty() ? "wavechat.shots.none" : "wavechat.gallery.no_results"),
					width / 2, height / 2, 0xFF888888);
			maxScroll = 0;
			return;
		}

		int preferred = CARD_WIDTHS[sizeIndex];
		int available = width - SIDE * 2;
		int columns = Math.max(1, (available + GAP) / (preferred + GAP));
		int cardW = (available - (columns - 1) * GAP) / columns;
		int cardH = Math.max(60, Math.round(cardW * 9.0F / 16.0F));
		int y = TOP + 8 - (int) scroll;
		int column = 0;
		LocalDate group = null;

		graphics.enableScissor(0, TOP, width, height);
		for (Shot shot : visible) {
			LocalDate date = shot.date();
			if (!date.equals(group)) {
				if (column != 0) {
					y += cardH + GAP;
					column = 0;
				}
				if (y + 16 >= TOP && y < height) {
					graphics.fill(SIDE, y + 7, width / 2 - 55, y + 8, 0xFF303030);
					graphics.fill(width / 2 + 55, y + 7, width - SIDE, y + 8, 0xFF303030);
					graphics.drawCenteredString(font, dateLabel(date), width / 2, y + 3, 0xFFD0D0D0);
				}
				y += 20;
				group = date;
			}

			int x = SIDE + column * (cardW + GAP);
			if (y + cardH >= TOP && y < height) {
				shot.ensureLoading();
				shot.uploadIfReady();
				renderCard(graphics, shot, x, y, cardW, cardH, mouseX, mouseY);
				cards.add(new Card(shot, x, y, cardW, cardH));
			}
			column++;
			if (column >= columns) {
				column = 0;
				y += cardH + GAP;
			}
		}
		if (column != 0) {
			y += cardH + GAP;
		}
		graphics.disableScissor();
		maxScroll = Math.max(0, y + (int) scroll - height + 10);
		scroll = Math.max(0, Math.min(maxScroll, scroll));
	}

	private void renderCard(GuiGraphics graphics, Shot shot, int x, int y, int w, int h,
			int mouseX, int mouseY) {
		boolean hover = inside(mouseX, mouseY, x, y, w, h);
		boolean chosen = selected.contains(shot.path);
		int border = chosen ? 0xFF249EFF : hover ? 0xFFE8E8E8 : 0xFF454545;
		int thick = chosen ? 2 : 1;
		graphics.fill(x - thick, y - thick, x + w + thick, y + h + thick, border);
		graphics.fill(x, y, x + w, y + h, 0xFF0A0A0A);
		if (shot.asset != null) {
			float scale = Math.min(w / (float) shot.asset.frameWidth(), h / (float) shot.asset.frameHeight());
			int imageW = Math.max(1, Math.round(shot.asset.frameWidth() * scale));
			int imageH = Math.max(1, Math.round(shot.asset.frameHeight() * scale));
			shot.asset.setBlur(scale < 1.0F);
			ChatMediaRenderer.drawWhole(graphics, shot.asset,
					x + (w - imageW) / 2, y + (h - imageH) / 2, imageW, imageH, 1.0F);
		}
		if (ScreenshotLibrary.isFavorite(shot.path)) {
			graphics.drawString(font, "★", x + w - 12, y + 4, 0xFFFFD34E, false);
		}
		if (ScreenshotLibrary.isUploaded(shot.path)) {
			graphics.drawString(font, "↑", x + 4, y + 4, 0xFF6FC3FF, false);
		}
		if (hover) {
			renderCardActions(graphics, shot, x, y, w, h, mouseX, mouseY);
		}
	}

	private void renderCardActions(GuiGraphics graphics, Shot shot, int x, int y, int w, int h,
			int mouseX, int mouseY) {
		graphics.fill(x, y + h - ACTION_H, x + w, y + h, 0xD8080808);
		int buttonW = w / ACTION_ICONS.length;
		for (int i = 0; i < ACTION_ICONS.length; i++) {
			int bx = x + i * buttonW;
			boolean over = inside(mouseX, mouseY, bx, y + h - ACTION_H, buttonW, ACTION_H);
			if (i == DELETE) {
				boolean armed = ShotDelete.isArmed(shot.path);
				if (armed || over) {
					graphics.fill(bx, y + h - ACTION_H, bx + buttonW, y + h, armed ? 0xFFB03030 : 0xFF505050);
				}
				ShotDelete.drawIcon(graphics, bx + buttonW / 2, y + h - 10, 0xFFFFFFFF);
				if (over) {
					setTooltipForNextRenderPass(Component.translatable(
							armed ? "wavechat.shot.delete_confirm" : ACTION_KEYS[i]));
				}
				continue;
			}
			if (over) {
				graphics.fill(bx, y + h - ACTION_H, bx + buttonW, y + h, 0xFF505050);
			}
			String icon = i == 2 && !ScreenshotLibrary.isFavorite(shot.path) ? "☆" : ACTION_ICONS[i];
			int color = i == 2 && ScreenshotLibrary.isFavorite(shot.path) ? 0xFFFFD34E : 0xFFFFFFFF;
			graphics.drawCenteredString(font, icon, bx + buttonW / 2, y + h - 14, color);
			if (over) {
				setTooltipForNextRenderPass(Component.translatable(ACTION_KEYS[i]));
			}
		}
	}

	private List<Shot> filteredShots() {
		String query = search == null ? "" : search.getValue().trim().toLowerCase(Locale.ROOT);
		return shots.stream()
				.filter(shot -> switch (tab) {
					case ALL -> true;
					case FAVORITES -> ScreenshotLibrary.isFavorite(shot.path);
					case UPLOADS -> ScreenshotLibrary.isUploaded(shot.path);
				})
				.filter(shot -> query.isEmpty()
						|| shot.path.getFileName().toString().toLowerCase(Locale.ROOT).contains(query))
				.toList();
	}

	private Component dateLabel(LocalDate date) {
		LocalDate today = LocalDate.now();
		if (date.equals(today)) {
			return Component.translatable("wavechat.gallery.today");
		}
		if (date.equals(today.minusDays(1))) {
			return Component.translatable("wavechat.gallery.yesterday");
		}
		return Component.literal(date.toString());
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
		if (!search.visible && inside(mouseX, mouseY, width - 64, 7, 24, 18)) {
			search.visible = true;
			setFocused(search);
			return true;
		}
		if (inside(mouseX, mouseY, width - 32, 7, 24, 18)) {
			Util.getPlatform().openPath(directory);
			return true;
		}

		int x = SIDE;
		for (Tab value : Tab.values()) {
			int w = font.width(Component.translatable(value.key)) + 16;
			if (inside(mouseX, mouseY, x, 35, w, 18)) {
				tab = value;
				scroll = 0;
				return true;
			}
			x += w + 2;
		}
		if (inside(mouseX, mouseY, x + 6, 35, font.width(Component.translatable("wavechat.gallery.album")) + 16, 18)) {
			minecraft.setScreen(new AlbumScreen(this));
			return true;
		}
		int controlsX = width - 106;
		if (inside(mouseX, mouseY, controlsX, 37, 20, 16)) {
			sizeIndex = Math.max(0, sizeIndex - 1);
			scroll = 0;
			return true;
		}
		if (inside(mouseX, mouseY, controlsX + 50, 37, 20, 16)) {
			sizeIndex = Math.min(CARD_WIDTHS.length - 1, sizeIndex + 1);
			scroll = 0;
			return true;
		}

		for (Card card : cards) {
			if (!inside(mouseX, mouseY, card.x, card.y, card.w, card.h)) {
				continue;
			}
			if (inside(mouseX, mouseY, card.x, card.y + card.h - ACTION_H, card.w, ACTION_H)) {
				int action = Math.min(ACTION_ICONS.length - 1,
						(int) ((mouseX - card.x) / (card.w / (double) ACTION_ICONS.length)));
				runAction(card.shot, action);
			} else if (ShotDelete.addingToSelection()) {
				ShotDelete.disarm();
				if (!selected.remove(card.shot.path)) {
					selected.add(card.shot.path);
				}
			} else {
				ShotDelete.disarm();
				selected.clear();
				selected.add(card.shot.path);
			}
			return true;
		}
		return super.mouseClicked(mouseX, mouseY, button);
	}

	private void runAction(Shot shot, int action) {
		if (action != DELETE) {
			ShotDelete.disarm();
		}
		switch (action) {
			case DELETE -> {
				// Two clicks: the first one only turns the button red.
				if (ShotDelete.confirm(shot.path)) {
					deleteShots(java.util.List.of(shot.path));
				}
			}
			case 0 -> ImageSources.sendFileToDiscordAsync(shot.path);
			case 1 -> ScreenshotClipboard.copy(shot.path);
			case 2 -> ScreenshotLibrary.toggleFavorite(shot.path);
			case 3 -> minecraft.setScreen(new ScreenshotEditorScreen(this, shot.path));
			case 4 -> UploadService.albumAdd(shot.path, null);
			default -> { }
		}
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (mouseY >= TOP) {
			scroll = Math.max(0, Math.min(maxScroll, scroll - scrollY * 36.0));
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	/** Deletes from disk and takes them off the gallery (and off the pause-menu shelf). */
	private void deleteShots(java.util.Collection<Path> paths) {
		java.util.Set<Path> gone = java.util.Set.copyOf(paths);
		ShotDelete.delete(gone);
		shots.removeIf(shot -> {
			if (gone.contains(shot.path) && !Files.exists(shot.path)) {
				shot.close();
				return true;
			}
			return false;
		});
		selected.removeIf(path -> !Files.exists(path));
	}

	@Override
	public boolean keyPressed(int key, int scanCode, int modifiers) {
		// Delete (or Backspace outside the search box): twice, to delete the selection.
		if ((key == 261 || key == 259) && !search.isFocused() && !selected.isEmpty()) {
			java.util.Set<Path> what = java.util.Set.copyOf(selected);
			if (ShotDelete.confirm(what)) {
				deleteShots(what);
			}
			return true;
		}
		if (key == 256 && !selected.isEmpty() && !search.visible) {
			ShotDelete.disarm();
			selected.clear();
			return true;
		}
		if (key == 256 && search.visible) {
			search.setValue("");
			search.visible = false;
			setFocused(null);
			return true;
		}
		return super.keyPressed(key, scanCode, modifiers);
	}

	private void drawButton(GuiGraphics graphics, int x, int y, int w, int h,
			String label, boolean hover, boolean enabled) {
		graphics.fill(x, y, x + w, y + h, 0xFF090909);
		graphics.fill(x + 1, y + 1, x + w - 1, y + h - 1,
				!enabled ? 0xFF202020 : hover ? 0xFF656565 : 0xFF383838);
		graphics.drawCenteredString(font, label, x + w / 2, y + (h - 8) / 2,
				enabled ? 0xFFFFFFFF : 0xFF707070);
	}

	private static boolean isImage(Path path) {
		String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
		return Files.isRegularFile(path) && ImageSources.EXTS.stream().anyMatch(name::endsWith);
	}

	private static long mtime(Path path) {
		try {
			return Files.getLastModifiedTime(path).toMillis();
		} catch (Exception e) {
			return 0L;
		}
	}

	private static boolean inside(double mx, double my, int x, int y, int w, int h) {
		return mx >= x && mx < x + w && my >= y && my < y + h;
	}

	@Override
	public void onClose() {
		for (Shot shot : shots) {
			shot.close();
		}
		minecraft.setScreen(parent);
	}

	private enum Tab {
		ALL("wavechat.gallery.all"),
		FAVORITES("wavechat.gallery.favorites"),
		UPLOADS("wavechat.gallery.uploads");

		final String key;

		Tab(String key) {
			this.key = key;
		}
	}

	private static final class Shot {
		final Path path;
		final long modified;
		volatile DecodedMedia decoded;
		volatile boolean loading;
		volatile boolean closed;
		MediaAsset asset;

		Shot(Path path, long modified) {
			this.path = path;
			this.modified = modified;
		}

		LocalDate date() {
			return Instant.ofEpochMilli(modified).atZone(ZoneId.systemDefault()).toLocalDate();
		}

		void ensureLoading() {
			if (loading || closed || asset != null) {
				return;
			}
			loading = true;
			THUMB_LOADER.execute(() -> {
				try {
					DecodedMedia result = MediaDecoder.decode(Files.readAllBytes(path), 512, 1, 1.0);
					if (closed) {
						result.close();
					} else {
						decoded = result;
					}
				} catch (Throwable e) {
					WaveMotes.LOGGER.warn("[WaveChat] gallery thumbnail: {}", e.toString());
				}
			});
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

	private record Card(Shot shot, int x, int y, int w, int h) {}
}
