package xyz.w4ve.wavemotes.client.upload;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.WaveChatScreen;
import xyz.w4ve.wavemotes.client.WaveMotesConfig;
import xyz.w4ve.wavemotes.client.media.ChatMediaRenderer;
import xyz.w4ve.wavemotes.client.media.DecodedMedia;
import xyz.w4ve.wavemotes.client.media.MediaAsset;
import xyz.w4ve.wavemotes.client.media.MediaDecoder;
import xyz.w4ve.wavemotes.client.upload.UploadService.DiscordChannel;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * You see the image before sending it and you can put text on it, like in Discord.
 *
 * <p>Before, every entry point (Ctrl+V, drag, the screenshot panel) uploaded
 * straight away: there was no way to change your mind nor to go with the image
 * with a sentence, and the text had to go in a separate message that arrived out
 * of order on top of that.
 *
 * <p>The thumbnail is decoded on a background thread and uploaded to the GPU on
 * the first frame that has it ready: opening this cannot cost a stutter, least of
 * all with a long GIF. It reuses the chat decoder and atlas, so a GIF previews
 * animated with no extra code.
 */
public class ComposeScreen extends Screen implements WaveChatScreen {
	/** How much of the screen the preview may take up, in width and in height. */
	private static final float MAX_W = 0.6F;
	private static final float MAX_H = 0.5F;
	private static final int GAP = 8;
	private static final int CAPTION_MAX = 200;

	private final Screen parent;
	private final byte[] data;
	private final String filename;
	private final Path sourcePath;
	private final DiscordChannel discordChannel;

	private EditBox caption;
	private volatile DecodedMedia decoded;
    private volatile boolean closed;
	private volatile boolean failed;
	private MediaAsset asset;
	private boolean sent;

	/** Tab in the text: the options found on the first press, and which one is in. */
	private List<String> tabOptions;
	private int tabIndex;
	private String tabHead = "";
	private String tabTail = "";
	/** The text as Tab left it: if it changes, the next Tab starts a new search. */
	private String tabLeft;
	/** The live @ popup, recomputed only when the word under the cursor changes. */
	private volatile String liveWord;
	private List<xyz.w4ve.wavemotes.client.DiscordMentions.Entry> liveMatches = List.of();

	public ComposeScreen(Screen parent, byte[] data, String filename) {
		this(parent, data, filename, null);
	}

	public ComposeScreen(Screen parent, byte[] data, String filename, Path sourcePath) {
		this(parent, data, filename, sourcePath, null);
	}

	public ComposeScreen(Screen parent, byte[] data, String filename, Path sourcePath,
			DiscordChannel discordChannel) {
		super(Component.translatable(discordChannel == null
				? "screen.wavechat.compose" : "screen.wavechat.compose_discord"));
		this.parent = parent;
		this.data = data;
		this.filename = filename;
		this.sourcePath = sourcePath;
		this.discordChannel = discordChannel;
		decode();
	}

	private void decode() {
		Thread t = new Thread(() -> {
			try {
				WaveMotesConfig cfg = WaveMotesConfig.get();
				var result=MediaDecoder.decode(data,cfg.mediaMaxPixels,cfg.mediaMaxFrames,cfg.mediaMaxMegapixels);
                synchronized(this){if(closed)result.close();else decoded=result;}
			} catch (Throwable e) {
				failed = true;
				WaveMotes.LOGGER.warn("[WaveChat] could not preview {}: {}", filename, e.toString());
			}
		}, "WaveChat-Compose");
		t.setDaemon(true);
		t.start();
	}

	@Override
	protected void init() {
        String draft=caption==null?"":caption.getValue();
        if(closed){closed=false;failed=false;decode();}
		int boxW = Math.min(320, this.width - 40);
		int y = this.height - 58;
		caption = new EditBox(this.font, (this.width - boxW) / 2, y, boxW, 20,
				Component.translatable("wavechat.compose.caption"));
		caption.setMaxLength(CAPTION_MAX);
		caption.setHint(Component.translatable("wavechat.compose.hint"));
        caption.setValue(draft);
		addRenderableWidget(caption);
		setInitialFocus(caption);

		int btnW = 100;
		addRenderableWidget(Button.builder(Component.translatable("wavechat.compose.send"),
				b -> send()).bounds(this.width / 2 - btnW - GAP / 2, y + 26, btnW, 20).build());
		addRenderableWidget(Button.builder(Component.translatable("gui.cancel"),
				b -> onClose()).bounds(this.width / 2 + GAP / 2, y + 26, btnW, 20).build());
	}

	private void send() {
		if (sent) {
			return;
		}
		sent = true;
		Runnable success = sourcePath == null ? null : () -> ScreenshotLibrary.markUploaded(sourcePath);
		if (discordChannel == null) {
			UploadService.send(data, filename, caption.getValue().trim(), success);
		} else {
			UploadService.sendToDiscord(data, filename, caption.getValue().trim(),
					discordChannel, success);
		}
		// Back to the screen we came from, not to the bare game: if the composer was
		// opened from chat, chat is still open and you can carry on typing. Never to
		// another composer: that is how the same image went out twice (the one
		// below showed up again, empty, and Enter sent it).
		this.minecraft.setScreen(outside(parent));
	}

	private static Screen outside(Screen screen) {
		while (screen instanceof ComposeScreen compose) {
			screen = compose.parent;
		}
		return screen;
	}

	/** The word the cursor is at the end of, and where it starts. */
	private int wordStart(String text, int cursor) {
		int start = cursor;
		while (start > 0 && !Character.isWhitespace(text.charAt(start - 1))) {
			start--;
		}
		return start;
	}

	/**
	 * What Tab can put in place of the word: with @, Discord members (the same list
	 * and the same text the chat inserts, which the bot turns into a ping); without
	 * it, the players online.
	 */
	private List<String> optionsFor(String word) {
		List<String> out = new ArrayList<>();
		if (word.startsWith("@")) {
			for (var entry : xyz.w4ve.wavemotes.client.DiscordMentions.matching(word.substring(1))) {
				out.add("@" + entry.mention());
			}
			return out;
		}
		if (word.isEmpty() || this.minecraft == null || this.minecraft.getConnection() == null) {
			return out;
		}
		String wanted = word.toLowerCase(Locale.ROOT);
		this.minecraft.getConnection().getOnlinePlayers().forEach(player -> {
			String name = player.getProfile().getName();
			if (name != null && name.toLowerCase(Locale.ROOT).startsWith(wanted)
					&& name.matches("[A-Za-z0-9_]{1,16}")) {
				out.add(name);
			}
		});
		out.sort(String.CASE_INSENSITIVE_ORDER);
		return out;
	}

	/** First Tab searches; the next ones cycle (Shift+Tab goes back). */
	private void complete(boolean back) {
		String text = caption.getValue();
		if (tabOptions == null || !text.equals(tabLeft)) {
			int cursor = Math.min(caption.getCursorPosition(), text.length());
			int start = wordStart(text, cursor);
			List<String> options = optionsFor(text.substring(start, cursor));
			if (options.isEmpty()) {
				tabOptions = null;
				return;
			}
			tabOptions = options;
			tabIndex = back ? options.size() - 1 : 0;
			tabHead = text.substring(0, start);
			tabTail = text.substring(cursor);
		} else {
			int n = tabOptions.size();
			tabIndex = (tabIndex + (back ? n - 1 : 1)) % n;
		}
		String option = tabOptions.get(tabIndex);
		String result = tabHead + option + tabTail;
		if (result.length() > CAPTION_MAX) {
			return;
		}
		caption.setValue(result);
		caption.setCursorPosition(tabHead.length() + option.length());
		tabLeft = caption.getValue();
	}

	/** The little list over the text box, like the one chat shows when typing @. */
	private void renderSuggestions(GuiGraphics g) {
		if (caption == null) {
			return;
		}
		String text = caption.getValue();
		List<String> labels = new ArrayList<>();
		int selected = -1;
		if (tabOptions != null && text.equals(tabLeft)) {
			labels.addAll(tabOptions);
			selected = tabIndex;
		} else {
			tabOptions = null;
			int cursor = Math.min(caption.getCursorPosition(), text.length());
			String word = text.substring(wordStart(text, cursor), cursor);
			if (!word.startsWith("@")) {
				return;
			}
			if (!word.equals(liveWord)) {
				liveWord = word;
				if (!xyz.w4ve.wavemotes.client.DiscordMentions.loaded()) {
					xyz.w4ve.wavemotes.client.DiscordMentions.refresh(() -> liveWord = null);
				}
				liveMatches = xyz.w4ve.wavemotes.client.DiscordMentions.matching(word.substring(1));
			}
			for (var entry : liveMatches) {
				labels.add(entry.label());
			}
			selected = 0;
		}
		if (labels.isEmpty()) {
			return;
		}
		int shown = Math.min(6, labels.size());
		int first = Math.max(0, Math.min(selected - shown / 2, labels.size() - shown));
		int w = 0;
		for (int i = first; i < first + shown; i++) {
			w = Math.max(w, this.font.width(labels.get(i)));
		}
		w += 6;
		int x = caption.getX();
		int lineH = 12;
		int bottom = caption.getY() - 2;
		int top = bottom - shown * lineH;
		g.fill(x, top, x + w, bottom, 0xD0000000);
		for (int i = 0; i < shown; i++) {
			int index = first + i;
			g.drawString(this.font, labels.get(index), x + 3, top + i * lineH + 2,
					index == selected ? 0xFFFFFF00 : 0xFFAAAAAA);
		}
	}

	@Override
	public boolean keyPressed(int key, int scan, int modifiers) {
		// Enter sends, even if the focus is on the button or nowhere at all.
		if (key == 257 || key == 335) {
			send();
			return true;
		}
		// Tab completes names in the text (with @, Discord members) instead of
		// jumping to the buttons: that is what everybody expects from chat.
		if (key == 258 && caption != null && getFocused() == caption) {
			complete((modifiers & 1) != 0);
			return true;
		}
		return super.keyPressed(key, scan, modifiers);
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
		super.render(g, mouseX, mouseY, delta);
		renderSuggestions(g);
		g.drawCenteredString(this.font, this.title, this.width / 2, 14, 0xFFFFFFFF);
		if (discordChannel != null) {
			g.drawCenteredString(this.font,
					Component.translatable("wavechat.discord.destination", "#" + discordChannel.name()),
					this.width / 2, 26, 0xFF65B8FF);
		}

		DecodedMedia pending = decoded;
		if (pending != null && asset == null) {
			decoded = null;
			try {
				asset = MediaAsset.upload(pending);
			} catch (Throwable e) {
				pending.close();
				failed = true;
				WaveMotes.LOGGER.warn("[WaveChat] could not upload the preview: {}", e.toString());
			}
		}

		int top = discordChannel == null ? 30 : 38;
		int available = this.height - 100 - top;
		if (failed) {
			g.drawCenteredString(this.font, Component.translatable("wavechat.compose.failed"),
					this.width / 2, top + available / 2, 0xFFFF8080);
			return;
		}
		if (asset == null) {
			g.drawCenteredString(this.font, Component.translatable("wavechat.compose.loading"),
					this.width / 2, top + available / 2, 0xFFAAAAAA);
			return;
		}

		int maxW = (int) (this.width * MAX_W);
		int maxH = Math.min((int) (this.height * MAX_H), available);
		float scale = Math.min(1.0F, Math.min(maxW / (float) asset.frameWidth(),
				maxH / (float) asset.frameHeight()));
		int w = Math.max(1, Math.round(asset.frameWidth() * scale));
		int h = Math.max(1, Math.round(asset.frameHeight() * scale));
		int x = (this.width - w) / 2;
		int y = top + (available - h) / 2;

		asset.setBlur(scale < 1.0F);
		g.fill(x - 1, y - 1, x + w + 1, y + h + 1, 0xFF3F3F3F);
		ChatMediaRenderer.drawWhole(g, asset, x, y, w, h, 1.0F);

		Component info = Component.translatable("wavechat.compose.info",
				asset.frameWidth() + "x" + asset.frameHeight(), data.length / 1024);
		g.drawCenteredString(this.font, info, this.width / 2, y + h + 6, 0xFF909090);
	}

	@Override
	public void onClose() {
		this.minecraft.setScreen(parent);
	}

	@Override
	public void removed() {
        synchronized(this){closed=true;}
		// The preview is ours and shared with nobody: if it is not released here, it
		// sits there taking up VRAM until you close the game.
		if (asset != null) {
			asset.close();
			asset = null;
		}
		DecodedMedia pending;synchronized(this){pending=decoded;decoded=null;}if(pending!=null)pending.close();
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	/** Opens the composer from any thread. */
	public static void open(byte[] data, String filename) {
		open(data, filename, null);
	}

	/** Opens the composer keeping the path, to mark Uploads when it finishes. */
	public static void open(byte[] data, String filename, Path sourcePath) {
		Minecraft mc = Minecraft.getInstance();
		mc.execute(() -> {
			// Ctrl+V twice (or held down) used to stack two composers of the same
			// image: you sent the top one and the bottom one came back. The same
			// image is ignored; a different one replaces the open composer.
			if (mc.screen instanceof ComposeScreen open && Arrays.equals(open.data, data)) {
				return;
			}
			mc.setScreen(new ComposeScreen(outside(mc.screen), data, filename, sourcePath));
		});
	}
}
