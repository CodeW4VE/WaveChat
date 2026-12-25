package xyz.w4ve.wavemotes.client.reply;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import xyz.w4ve.wavemotes.client.EmoteCatalog;
import xyz.w4ve.wavemotes.client.media.ChatMediaRenderer;
import xyz.w4ve.wavemotes.client.media.AnimatedEmotes;
import xyz.w4ve.wavemotes.client.media.MediaAsset;
import xyz.w4ve.wavemotes.client.media.MediaStore;
import xyz.w4ve.wavemotes.client.media.RecentMedia;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The dropdown that opens from the chat bar button: emotes and recent images.
 *
 * <p>Asked for by Hugo. Until now the only way to use an emote was to remember
 * its name and type {@code :whatever}, which with two thousand emojis in the
 * catalog is asking people to guess; and there was no way at all to repeat a GIF.
 *
 * <p>It is deliberately not a separate {@code Screen}: if it were, opening it
 * would close chat and you would lose what you had typed. It is a panel that the
 * chat mixin itself draws and handles clicks for, on top of the bar.
 *
 * <p><b>The recent ones are the ones that went through chat</b>, not a search
 * engine. The tab says "Recent" and not "GIFs" because it also carries
 * screenshots and still images: promising GIFs and showing something else is
 * confusing. Discord has Tenor behind it; we do not, but in practice what people
 * want to forward is the GIF they just saw. And it comes for free: the token
 * already carries the id and the size, the file is already in the disk cache, and
 * sending it again is writing the same token, which is plain text. Zero server.
 */
public final class EmotePicker {
	public static final int WIDTH = 176;
	/** 118 until 5.0.4; the search row took 12 and the grid keeps its five rows. */
	public static final int HEIGHT = 130;

	private static final int PAD = 4;
	/** Alto de la fila de pestanas. */
	private static final int TABS = 13;
	/** Height of the status line at the bottom (emote name, warning). */
	private static final int FOOT = 10;
	/**
	 * The search row under the tabs. Typing always filtered (since the picker
	 * existed), but the only sign was the tab title turning into ":abc", and
	 * nobody found it: AmISalt asked for a search box on 13-dec-2026 while having
	 * one. Now it looks like a box and says what to do.
	 */
	private static final int SEARCH = 12;
	/** Longer than any emote name; past this the box would overflow. */
	private static final int MAX_FILTER = 24;

	private static final int CELL = 18;
	private static final int THUMB_W = 54;
	private static final int THUMB_H = 34;

	private static final int BG = 0xEE100010;
	private static final int BORDER = 0xFF6A5ACD;
	private static final int HOVER = 0x50FFFFFF;
	private static final int TAB_ON = 0x40FFFFFF;

	/**
	 * The three tabs. The Discord emojis go in their own and are NOT mixed in with
	 * the MineWave ones: there are almost two thousand of them and they would eat
	 * ours, which are the ones people are looking for.
	 */
	private enum Tab { EMOTES, DISCORD, RECENT }

	/**
	 * The tab is remembered between openings: if you send three GIFs in a row, the
	 * panel opens where you left it.
	 */
	private static Tab tab = Tab.EMOTES;
	/**
	 * React... has its own memory and only two tabs: the MineWave emotes (they are
	 * on the Discord server too, so the bot can react with them) and the Discord
	 * emojis. It starts on ours, which are the ones people react with.
	 */
	private static Tab reactionTab = Tab.EMOTES;

	private final int x;
	private final int y;
	private final boolean signs;
	private final boolean reactions;
	private final List<EmoteCatalog.Entry> emotes = new ArrayList<>();
	private final List<EmoteCatalog.Entry> discord = new ArrayList<>();
	private final List<EmoteCatalog.Entry> shown = new ArrayList<>();
	private final List<RecentMedia.Item> recent = new ArrayList<>();
	private String filter = "";
	private int scroll;

	public EmotePicker(int x, int y) {
		this(x, y, false);
	}

	/**
	 * With {@code signs} on it only offers the MineWave emotes, in a single tab.
	 *
	 * <p>A sign stores plain text and whoever reads it may not have the mod: what
	 * goes on it has to be a glyph that the server resource pack draws for
	 * everybody. Discord emoji only look like emoji in WaveChat's own font (see
	 * EmojiFont), and a GIF on a sign would be a token nobody can see.
	 */
	public EmotePicker(int x, int y, boolean signs) {
		this(x, y, signs, false);
	}

	public EmotePicker(int x, int y, boolean signs, boolean reactions) {
		this.reactions = reactions;
		this.x = x;
		this.y = y;
		this.signs = signs;
		if (signs) {
			for (String name : EmoteCatalog.builtinNames()) {
				String glyph = EmoteCatalog.builtinInsert(name);
				if (glyph != null) {
					emotes.add(new EmoteCatalog.Entry(name, glyph, false));
				}
			}
		} else {
			// No cap: a grid that scrolls has to offer every emote (see matching).
			for (EmoteCatalog.Entry e : EmoteCatalog.matching("", Integer.MAX_VALUE)) {
				// For a reaction only our own emotes: the bot turns each one into the
				// server's Discord emoji. A saved emote from another server is not
				// something the bot can react with.
				if (!reactions || !e.discord()) {
					emotes.add(e);
				}
			}
			discord.addAll(EmoteCatalog.discordAll("", reactions));
			recent.addAll(RecentMedia.all());
		}
		refilter();
	}

	public boolean isEmpty() {
		return emotes.isEmpty();
	}

	/** The tab on screen: always the emotes one on a sign. */
	private Tab current() {
		return reactions ? reactionTab : signs ? Tab.EMOTES : tab;
	}

	// ------------------------------------------------------------- geometria

	private int cols() {
		return current() == Tab.RECENT
				? Math.max(1, (WIDTH - 2 * PAD) / THUMB_W)
				: (WIDTH - 2 * PAD) / CELL;
	}

	private int rowHeight() {
		return current() == Tab.RECENT ? THUMB_H : CELL;
	}

	/** Recent has nothing to search by name (files with a hash), so no box there. */
	private boolean searchable() {
		return current() != Tab.RECENT;
	}

	private int gridTop() {
		return y + TABS + 1 + (searchable() ? SEARCH : 0);
	}

	private int visibleRows() {
		return Math.max(1, (HEIGHT - TABS - FOOT - 2 - (searchable() ? SEARCH : 0)) / rowHeight());
	}

	private int count() {
		return current() == Tab.RECENT ? recent.size() : shown.size();
	}

	private int indexAt(double mouseX, double mouseY) {
		// floor and not a cast: a cast rounds -0.5 to 0, and a click on the search
		// box (just above the grid) would pick the first emote.
		int gx = (int) Math.floor((mouseX - (x + PAD)) / (current() == Tab.RECENT ? THUMB_W : CELL));
		int gy = (int) Math.floor((mouseY - gridTop()) / rowHeight());
		if (gx < 0 || gx >= cols() || gy < 0 || gy >= visibleRows()) {
			return -1;
		}
		int index = (gy + scroll) * cols() + gx;
		return index >= 0 && index < count() ? index : -1;
	}

	public boolean inside(double mouseX, double mouseY) {
		return mouseX >= x && mouseX < x + WIDTH && mouseY >= y && mouseY < y + HEIGHT;
	}

	// --------------------------------------------------------------- entrada

	private void refilter() {
		shown.clear();
		String f = filter.toLowerCase(Locale.ROOT);
		for (EmoteCatalog.Entry e : current() == Tab.DISCORD ? discord : emotes) {
			if (f.isEmpty() || e.name().toLowerCase(Locale.ROOT).contains(f)) {
				shown.add(e);
			}
		}
		scroll = 0;
	}

	public void type(char c) {
		if (!searchable() || filter.length() >= MAX_FILTER) {
			// In GIFs there is nothing to filter by name: they are files with a hash.
			return;
		}
		filter = filter + c;
		refilter();
	}

	public boolean backspace() {
		if (current() == Tab.RECENT || filter.isEmpty()) {
			return false;
		}
		filter = filter.substring(0, filter.length() - 1);
		refilter();
		return true;
	}

	public void scroll(double delta) {
		int rows = (count() + cols() - 1) / cols();
		int max = Math.max(0, rows - visibleRows());
		scroll = Math.max(0, Math.min(max, scroll - (int) Math.signum(delta)));
	}

	/**
	 * Handles the click. Returns the text to insert in the bar, or null if the
	 * click inserts nothing (a tab, or empty space).
	 */
	public String clicked(double mouseX, double mouseY) {
		if (mouseY < y + TABS) {
			if (signs) {
				return null;
			}
			if (reactions) {
				Tab wanted = mouseX - x < WIDTH / 2.0 ? Tab.EMOTES : Tab.DISCORD;
				if (wanted != reactionTab) {
					reactionTab = wanted;
					filter = "";
					refilter();
				}
				return null;
			}
			int third = (int) ((mouseX - x) / (WIDTH / 3.0));
			Tab wanted = third <= 0 ? Tab.EMOTES : third == 1 ? Tab.DISCORD : Tab.RECENT;
			if (wanted != tab) {
				tab = wanted;
				// The typed filter belongs to the list you were looking at: it is cleared
				// on changing tab, otherwise the new one looks empty.
				filter = "";
				refilter();
			}
			return null;
		}
		int index = indexAt(mouseX, mouseY);
		if (index < 0) {
			return null;
		}
		return current() == Tab.RECENT
				? RecentMedia.token(recent.get(index)) + " "
				: shown.get(index).insert();
	}

	// ---------------------------------------------------------------- dibujo

	public void render(GuiGraphics g, Font font, int mouseX, int mouseY) {
		MediaStore.pumpUploads();
		// Same layer as the vanilla tooltips: chat is drawn high and would cover it
		// otherwise.
		g.pose().pushPose();
		g.pose().translate(0.0F, 0.0F, 400.0F);
		try {
			draw(g, font, mouseX, mouseY);
		} finally {
			g.pose().popPose();
			g.flush();
		}
	}

	private void draw(GuiGraphics g, Font font, int mouseX, int mouseY) {
		g.fill(x, y, x + WIDTH, y + HEIGHT, BG);
		g.fill(x, y, x + WIDTH, y + 1, BORDER);
		g.fill(x, y + HEIGHT - 1, x + WIDTH, y + HEIGHT, BORDER);
		g.fill(x, y, x + 1, y + HEIGHT, BORDER);
		g.fill(x + WIDTH - 1, y, x + WIDTH, y + HEIGHT, BORDER);

		drawTabs(g, font);
		if (searchable()) {
			drawSearch(g, font);
		}

		int hovered = indexAt(mouseX, mouseY);
		if (current() == Tab.RECENT) {
			drawGifs(g, font, hovered);
		} else {
			drawEmotes(g, font, hovered);
		}
	}

	private void drawTabs(GuiGraphics g, Font font) {
		if (reactions) {
			int half = WIDTH / 2;
			int[] left = {x + 1, x + half};
			int[] right = {x + half, x + WIDTH - 1};
			Tab[] tabs = {Tab.EMOTES, Tab.DISCORD};
			Component[] labels = {
					Component.translatable("wavechat.picker.emotes"),
					Component.translatable("wavechat.picker.discord"),
			};
			for (int i = 0; i < 2; i++) {
				boolean active = current() == tabs[i];
				g.fill(left[i], y + 1, right[i], y + TABS, active ? TAB_ON : 0);
				g.drawString(font, font.plainSubstrByWidth(labels[i].getString(), half - 4),
						left[i] + 3, y + 3, active ? 0xFFFFFFFF : 0xFF9080B0, false);
			}
			g.fill(x + 1, y + TABS, x + WIDTH - 1, y + TABS + 1, 0x40FFFFFF);
			return;
		}
		if (signs) {
			g.fill(x + 1, y + 1, x + WIDTH - 1, y + TABS, TAB_ON);
			g.drawString(font, font.plainSubstrByWidth(
					Component.translatable("wavechat.picker.emotes").getString(), WIDTH - 8),
					x + 4, y + 3, 0xFFFFFFFF, false);
			g.fill(x + 1, y + TABS, x + WIDTH - 1, y + TABS + 1, 0x40FFFFFF);
			return;
		}
		int third = WIDTH / 3;
		int[] left = {x + 1, x + third, x + 2 * third};
		int[] right = {x + third, x + 2 * third, x + WIDTH - 1};
		Tab[] tabs = {Tab.EMOTES, Tab.DISCORD, Tab.RECENT};
		Component[] labels = {
				Component.translatable("wavechat.picker.emotes"),
				Component.translatable("wavechat.picker.discord"),
				Component.translatable("wavechat.picker.recent"),
		};
		for (int i = 0; i < 3; i++) {
			boolean active = current() == tabs[i];
			g.fill(left[i], y + 1, right[i], y + TABS, active ? TAB_ON : 0);
			g.drawString(font, font.plainSubstrByWidth(labels[i].getString(), third - 4),
					left[i] + 3, y + 3, active ? 0xFFFFFFFF : 0xFF9080B0, false);
		}
		g.fill(x + 1, y + TABS, x + WIDTH - 1, y + TABS + 1, 0x40FFFFFF);
	}

	/**
	 * A box that looks like one: dark inside, a hint while empty, the text and a
	 * blinking caret once you type. It never takes focus: the keyboard already
	 * belongs to the picker while it is open, so there is nothing to click.
	 */
	private void drawSearch(GuiGraphics g, Font font) {
		int left = x + PAD;
		int right = x + WIDTH - PAD;
		int top = y + TABS + 2;
		int bottom = top + SEARCH - 2;
		boolean typing = !filter.isEmpty();
		int edge = typing ? BORDER : 0x50FFFFFF;
		g.fill(left, top, right, bottom, 0x80000000);
		g.fill(left, top, right, top + 1, edge);
		g.fill(left, bottom - 1, right, bottom, edge);
		g.fill(left, top, left + 1, bottom, edge);
		g.fill(right - 1, top, right, bottom, edge);
		int textX = left + 3;
		int textY = top + 1;
		if (!typing) {
			g.drawString(font, font.plainSubstrByWidth(
					Component.translatable("wavechat.picker.search").getString(), right - textX - 2),
					textX, textY, 0xFF707070, false);
			return;
		}
		String text = font.plainSubstrByWidth(filter, right - textX - 8);
		g.drawString(font, text, textX, textY, 0xFFFFFFFF, false);
		if ((System.currentTimeMillis() / 500) % 2 == 0) {
			g.drawString(font, "_", textX + font.width(text), textY, 0xFFC0C0C0, false);
		}
	}

	private void drawEmotes(GuiGraphics g, Font font, int hovered) {
		int first = scroll * cols();
		for (int i = 0; i < visibleRows() * cols() && first + i < shown.size(); i++) {
			EmoteCatalog.Entry e = shown.get(first + i);
			int cx = x + PAD + (i % cols()) * CELL;
			int cy = gridTop() + (i / cols()) * CELL;
			if (first + i == hovered) {
				g.fill(cx, cy, cx + CELL - 1, cy + CELL - 1, HOVER);
			}
			String external = e.savedExternalFile();
			if (external != null) {
				g.flush();
				if (!AnimatedEmotes.drawSavedThumbnail(g, external,
						cx + 2, cy + 2, CELL - 4, CELL - 4)) {
					g.drawCenteredString(font, Component.literal("…"),
							cx + CELL / 2, cy + 5, 0xFF888888);
				}
			} else {
				drawFittedEmote(g, font, reactions ? xyz.w4ve.wavemotes.client.EmojiArt.flagGlyph(e.insert()) : e.insert(), cx, cy);
			}
		}
		if (shown.isEmpty()) {
			g.drawString(font, Component.translatable("wavechat.picker.no_match"),
					x + PAD, gridTop() + 4, 0xFF808080, false);
		} else if (hovered >= 0) {
			g.drawString(font, ":" + shown.get(hovered).name() + ":",
					x + PAD, y + HEIGHT - FOOT, 0xFFC0C0C0, false);
		}
	}

	/**
	 * The grid is only a thumbnail: banner emotes like :om: are up to 64 px wide
	 * on purpose and must keep looking like that in chat. Here they are scaled
	 * down proportionally inside their cell so they do not step on their neighbours.
	 */
	private static void drawFittedEmote(GuiGraphics g, Font font, String glyph, int cellX, int cellY) {
		Component shown = xyz.w4ve.wavemotes.client.EmojiFont.literal(glyph);
		int rawW = Math.max(1, font.width(shown));
		int rawH = Math.max(1, font.lineHeight);
		float scale = Math.min(1.0F, (CELL - 4.0F) / rawW);
		float shownW = rawW * scale;
		float shownH = rawH * scale;
		float x = cellX + (CELL - shownW) / 2.0F;
		float y = cellY + (CELL - shownH) / 2.0F;
		g.pose().pushPose();
		g.pose().translate(x, y, 0.0F);
		g.pose().scale(scale, scale, 1.0F);
		g.drawString(font, shown, 0, 0, 0xFFFFFFFF, false);
		g.pose().popPose();
	}

	private void drawGifs(GuiGraphics g, Font font, int hovered) {
		if (recent.isEmpty()) {
			g.drawString(font, Component.translatable("wavechat.picker.empty"),
					x + PAD, gridTop() + 4, 0xFF808080, false);
			return;
		}
		int first = scroll * cols();
		for (int i = 0; i < visibleRows() * cols() && first + i < recent.size(); i++) {
			RecentMedia.Item item = recent.get(first + i);
			int cx = x + PAD + (i % cols()) * THUMB_W;
			int cy = gridTop() + (i / cols()) * THUMB_H;
			int w = THUMB_W - 3;
			int h = THUMB_H - 3;

			MediaStore.Entry entry = MediaStore.get(item.id());
			MediaAsset asset = entry.asset();
			if (entry.state() == MediaStore.Entry.State.READY && asset != null) {
				// Fit without distorting: a 16:9 screenshot and a square GIF live together
				// in the same grid.
				float scale = Math.min(w / (float) asset.frameWidth(), h / (float) asset.frameHeight());
				int dw = Math.max(1, Math.round(asset.frameWidth() * scale));
				int dh = Math.max(1, Math.round(asset.frameHeight() * scale));
				asset.setBlur(true);
				ChatMediaRenderer.drawWhole(g, asset, cx + (w - dw) / 2, cy + (h - dh) / 2, dw, dh, 1.0F);
			} else {
				boolean error = entry.state() == MediaStore.Entry.State.ERROR;
				g.fill(cx, cy, cx + w, cy + h, error ? 0x40FF5555 : 0x30FFFFFF);
			}
			if (first + i == hovered) {
				g.fill(cx, cy, cx + w, cy + 1, 0xFFFFFFFF);
				g.fill(cx, cy + h - 1, cx + w, cy + h, 0xFFFFFFFF);
				g.fill(cx, cy, cx + 1, cy + h, 0xFFFFFFFF);
				g.fill(cx + w - 1, cy, cx + w, cy + h, 0xFFFFFFFF);
			}
		}
		if (hovered >= 0) {
			RecentMedia.Item item = recent.get(hovered);
			g.drawString(font, item.width() + "x" + item.height(),
					x + PAD, y + HEIGHT - FOOT, 0xFFC0C0C0, false);
		}
	}
}
