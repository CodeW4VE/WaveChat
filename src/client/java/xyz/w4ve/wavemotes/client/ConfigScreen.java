package xyz.w4ve.wavemotes.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import xyz.w4ve.wavemotes.client.media.MediaStore;
import xyz.w4ve.wavemotes.client.upload.ScreenshotPicker;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Tweakeroo-style settings screen: On/Off switches, a field to add individual
 * Discord emojis and the LIST of the added ones, each with its own delete
 * button (paginated). Vanilla widgets only (no malilib/YACL).
 * Opens with {@code /wc} or with the configurable key.
 */
public class ConfigScreen extends Screen implements WaveChatScreen {
	private static final int PER_PAGE = 8; // 2 columnas x 4 filas

	private static final int TAB_EMOTES = 0;
	private static final int TAB_CHAT = 1;
	private static final int TAB_SEND = 2;

	private static final List<Integer> SCALES = List.of(50, 75, 100, 125, 150, 200);
	private static final List<String> SCREENSHOT_UI_MODES = List.of("auto", "wavechat", "off");
	private static final List<String> SHELF_MODES = List.of("always", "pause", "off");
	private static final List<String> SCOPE_MODES =
			List.of(WaveChatScope.SCOPE_LISTED, WaveChatScope.SCOPE_EVERYWHERE);
	private static final List<Integer> MAX_LINES = List.of(4, 6, 8, 10, 14, 20);
	private static final List<String> CHAT_LINK_MODES = List.of("all", "minewave", "off");

	private final Screen parent;
	private final WaveMotesConfig cfg = WaveMotesConfig.get();

	private EditBox shortcodeBox;
	private EditBox mediaUrlBox;
	private int urlLabelY;
	private int sendHelpY;
	private int page = 0;
	private int listTop;
	private int tab = TAB_EMOTES;
	private Component feedback = Component.empty();
	private int feedbackColor = 0xFFFFFFFF;

	public ConfigScreen(Screen parent) {
		super(Component.translatable("screen.wavechat.title"));
		this.parent = parent;
	}

	/**
	 * Widest the panel gets. 240 was too narrow for its own labels: "Images and
	 * GIFs in chat: ON" did not fit in half of it, and this is the SHORT language.
	 * Spanish runs about a third longer.
	 */
	private static final int MAX_WIDTH = 360;
	private static final int MIN_WIDTH = 240;

	@Override
	protected void init() {
		// Follows the window instead of a fixed number: on a small GUI scale there is
		// room to spare, and on a big one there is not.
		int w = Math.max(MIN_WIDTH, Math.min(MAX_WIDTH, this.width - 40));
		int x = this.width / 2 - w / 2;

		// Tabs: the active one looks pressed in (disabled), like vanilla does.
		int tabW = (w - 8) / 3;
		int[] ids = {TAB_EMOTES, TAB_CHAT, TAB_SEND};
		String[] keys = {"tab.wavechat.emotes", "tab.wavechat.chat", "tab.wavechat.send"};
		for (int i = 0; i < ids.length; i++) {
			int id = ids[i];
			Button tabButton = Button.builder(Component.translatable(keys[i]), b -> {
				this.tab = id;
				this.rebuildWidgets();
			}).bounds(x + i * (tabW + 4), 30, tabW, 20).build();
			tabButton.active = (tab != id);
			addRenderableWidget(tabButton);
		}

		if (tab == TAB_CHAT) {
			initChatTab(x, 58, w);
		} else if (tab == TAB_SEND) {
			initSendTab(x, 58, w);
		} else {
			initEmotesTab(x, 58, w);
		}

		addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
				.bounds(x, this.height - 28, w, 20).build());
	}

	/** Imagenes y GIFs del chat. */
	private void initChatTab(int x, int y, int w) {
		int half = (w - 4) / 2;
		addRenderableWidget(CycleButton.onOffBuilder(cfg.chatMediaEnabled)
				.create(x, y, half, 20, Component.translatable("option.wavechat.chat_media"),
						(btn, val) -> cfg.chatMediaEnabled = val));
		addRenderableWidget(CycleButton.onOffBuilder(cfg.animatedEmotesEnabled)
				.create(x + half + 4, y, half, 20,
						Component.translatable("option.wavechat.animated_emotes"),
						(btn, val) -> cfg.animatedEmotesEnabled = val));
		y += 23;

		addRenderableWidget(CycleButton.onOffBuilder(cfg.richTagsEnabled)
				.create(x, y, half, 20, Component.translatable("option.wavechat.rich_tags"),
						(btn, val) -> cfg.richTagsEnabled = val));
		addRenderableWidget(CycleButton.onOffBuilder(cfg.signEmotesEnabled)
				.create(x + half + 4, y, half, 20,
						Component.translatable("option.wavechat.sign_emotes"),
						(btn, val) -> cfg.signEmotesEnabled = val));
		y += 23;

		addRenderableWidget(Button.builder(Component.translatable("option.wavechat.chat_look"),
				b -> this.minecraft.setScreen(new ChatLookScreen(this))).bounds(x, y, w, 20).build());
		y += 23;

		// Where the mod works. Right at the top of the tab because it decides
		// whether the rest of the settings do anything here at all.
		addRenderableWidget(CycleButton.<String>builder(
						v -> Component.translatable("option.wavechat.scope." + v))
				.withValues(SCOPE_MODES)
				.withInitialValue(cfg.serverScope)
				.create(x, y, half, 20, Component.translatable("option.wavechat.scope"),
						(btn, val) -> cfg.serverScope = val));
		addRenderableWidget(Button.builder(Component.translatable("option.wavechat.servers"), b -> {
			cfg.save();
			this.minecraft.setScreen(new ServerScopeScreen(this));
		}).bounds(x + half + 4, y, half, 20).build());
		y += 23;

		addRenderableWidget(CycleButton.onOffBuilder(cfg.notificationSoundAlwaysAudible)
				.create(x, y, half, 20, Component.translatable("option.wavechat.always_ping"),
						(btn, val) -> cfg.notificationSoundAlwaysAudible = val));
		// Vanilla chat does not detect URLs: without this, a link pasted from Discord
		// is dead text. Three states because the link is invented by the mod, and
		// outside MineWave some people would rather it did not.
		addRenderableWidget(CycleButton.<String>builder(
						v -> Component.translatable("option.wavechat.chat_links." + v))
				.withValues(CHAT_LINK_MODES)
				.withInitialValue(cfg.chatLinksMode)
				.create(x + half + 4, y, half, 20,
						Component.translatable("option.wavechat.chat_links"),
						(btn, val) -> cfg.chatLinksMode = val));
		y += 23;

		addRenderableWidget(CycleButton.onOffBuilder(cfg.chatFromInventory)
				.create(x + half + 4, y, half, 20,
						Component.translatable("option.wavechat.inventory_chat"),
						(btn, val) -> cfg.chatFromInventory = val));
		addRenderableWidget(Button.builder(Component.translatable(
				"option.wavechat.notification_sound"), b -> {
			cfg.save();
			this.minecraft.setScreen(new NotificationSoundScreen(this));
		}).bounds(x, y, half, 20).build());
		y += 23;

		addRenderableWidget(CycleButton.<Integer>builder(v -> Component.literal(v + "%"))
				.withValues(SCALES)
				.withInitialValue(nearest(SCALES, cfg.mediaScalePercent))
				.create(x, y, half, 20, Component.translatable("option.wavechat.media_scale"),
						(btn, val) -> cfg.mediaScalePercent = val));
		addRenderableWidget(CycleButton.<Integer>builder(v -> Component.literal(String.valueOf(v)))
				.withValues(MAX_LINES)
				.withInitialValue(nearest(MAX_LINES, cfg.mediaMaxLines))
				.create(x + half + 4, y, half, 20,
						Component.translatable("option.wavechat.media_lines"),
						(btn, val) -> cfg.mediaMaxLines = val));
		y += 24;

		// Grey where this community's hub has no translation: the option is
		// the community's to offer before it is the player's to take.
		var translate = CycleButton.onOffBuilder(cfg.autoTranslate)
				.create(x, y, half, 20, Component.translatable("option.wavechat.auto_translate"),
						(btn, val) -> cfg.autoTranslate = val);
		translate.active = xyz.w4ve.wavemotes.client.hub.Hubs.current() != null
				&& xyz.w4ve.wavemotes.client.hub.Hubs.can("translate");
		addRenderableWidget(translate);
		// Vanilla empties chat when a proxy moves you to another server (/server).
		addRenderableWidget(CycleButton.onOffBuilder(cfg.keepChatOnServerSwitch)
				.create(x + half + 4, y, half, 20, Component.translatable("option.wavechat.keep_chat"),
						(btn, val) -> cfg.keepChatOnServerSwitch = val));
		y += 24;

		// Where images are downloaded from. Editable here on purpose: if it is set
		// wrong no image shows up at all, and sending people to hand-edit a JSON to
		// climb out of that hole is not an option.
		this.urlLabelY = y;
		y += 11;
		mediaUrlBox = new EditBox(this.font, x, y, w - 104, 20,
				Component.translatable("option.wavechat.media_url"));
		mediaUrlBox.setMaxLength(200);
		mediaUrlBox.setValue(cfg.mediaBaseUrl);
		mediaUrlBox.setResponder(this::onMediaUrlTyped);
		addRenderableWidget(mediaUrlBox);
		addRenderableWidget(Button.builder(Component.translatable("option.wavechat.reset"), b -> {
			cfg.mediaBaseUrl = WaveMotesConfig.defaultMediaUrl();
			mediaUrlBox.setValue(cfg.mediaBaseUrl);
		}).bounds(x + w - 100, y, 48, 20).build());
		addRenderableWidget(Button.builder(Component.translatable("option.wavechat.media_clear"), b -> {
			int n = MediaStore.clearDisk();
			setFeedback(Component.translatable("wavechat.media.cleared", n), 0xFFAA00);
		}).bounds(x + w - 48, y, 48, 20).build());
	}

	/** Sending images from the game. */
	private void initSendTab(int x, int y, int w) {
		addRenderableWidget(CycleButton.onOffBuilder(cfg.uploadEnabled)
				.create(x, y, w, 20, Component.translatable("option.wavechat.upload"),
						(btn, val) -> cfg.uploadEnabled = val));
		y += 27;

		addRenderableWidget(CycleButton.<String>builder(mode -> Component.translatable(
					"option.wavechat.screenshot_ui." + mode))
				.withValues(SCREENSHOT_UI_MODES)
				.withInitialValue(cfg.screenshotUiMode)
				.create(x, y, w, 20, Component.translatable("option.wavechat.shot_prompt"),
						(btn, val) -> cfg.screenshotUiMode = val));
		y += 27;

		// Separate from the setting above: turning off the shelf should not also turn
		// off the screenshot toast or access to the gallery.
		addRenderableWidget(CycleButton.<String>builder(mode -> Component.translatable(
					"option.wavechat.shelf." + mode))
				.withValues(SHELF_MODES)
				.withInitialValue(cfg.shelfMode)
				.create(x, y, w, 20, Component.translatable("option.wavechat.shelf"),
						(btn, val) -> cfg.shelfMode = val));
		y += 27;

		addRenderableWidget(Button.builder(Component.translatable("option.wavechat.shots"), b -> {
			cfg.save();
			this.minecraft.setScreen(new ScreenshotPicker(this));
		}).bounds(x, y, w, 20).build());
		y += 26;

		// The other two ways of sending have no button, so they are explained here.
		this.sendHelpY = y;
	}

	/**
	 * Validates as you type: anything that is not an http(s) URL is painted red
	 * and NOT saved, so nobody ends up with a broken config from a typo. The
	 * trailing slash is added automatically (the id is concatenated directly).
	 */
	private void onMediaUrlTyped(String raw) {
		String url = raw.trim();
		boolean ok = url.startsWith("http://") || url.startsWith("https://");
		mediaUrlBox.setTextColor(ok ? 0xE0E0E0 : 0xFF5555);
		if (ok) {
			cfg.mediaBaseUrl = url.endsWith("/") ? url : url + "/";
		}
	}

	/** The saved value may not be in the list: we look for the closest match. */
	private static Integer nearest(List<Integer> values, int current) {
		int best = values.get(0);
		for (int v : values) {
			if (Math.abs(v - current) < Math.abs(best - current)) {
				best = v;
			}
		}
		return best;
	}

	private void initEmotesTab(int x, int y, int w) {
		addRenderableWidget(CycleButton.onOffBuilder(cfg.builtinEmotesEnabled)
				.create(x, y, w, 20, Component.translatable("option.wavechat.builtin"),
						(btn, val) -> cfg.builtinEmotesEnabled = val));
		y += 23;

		addRenderableWidget(CycleButton.onOffBuilder(cfg.discordNativeEnabled)
				.create(x, y, w, 20, Component.translatable("option.wavechat.discord_all"),
						(btn, val) -> cfg.discordNativeEnabled = val));
		y += 23;

		addRenderableWidget(CycleButton.onOffBuilder(cfg.dynamicEmotesEnabled)
				.create(x, y, w, 20, Component.translatable("option.wavechat.dynamic"),
						(btn, val) -> cfg.dynamicEmotesEnabled = val));
		y += 27;

		// Agregar un shortcode suelto (ej. :skull:).
		shortcodeBox = new EditBox(this.font, x, y, w - 64, 20,
				Component.translatable("option.wavechat.add"));
		shortcodeBox.setHint(Component.literal(":skull:"));
		shortcodeBox.setMaxLength(64);
		addRenderableWidget(shortcodeBox);
		addRenderableWidget(Button.builder(Component.translatable("option.wavechat.add_btn"), b -> addShortcode())
				.bounds(x + w - 60, y, 60, 20).build());
		y += 26;

		// List header (the text itself is painted by render()).
		this.listTop = y + 12;

		List<String> added = new ArrayList<>(cfg.enabledNativeEmotes);
		int pages = Math.max(1, (added.size() + PER_PAGE - 1) / PER_PAGE);
		this.page = Math.max(0, Math.min(this.page, pages - 1));

		int colW = (w - 4) / 2;
		for (int i = 0; i < PER_PAGE; i++) {
			int idx = page * PER_PAGE + i;
			if (idx >= added.size()) break;
			final String name = added.get(idx);
			int bx = x + (i % 2) * (colW + 4);
			int by = this.listTop + (i / 2) * 22;
			String glyph = EmoteCatalog.discordInsert(name);
			Component label = Component.literal((glyph != null ? glyph + " " : "") + ":" + name + ": ✕");
			addRenderableWidget(Button.builder(label, b -> {
				cfg.enabledNativeEmotes.remove(name);
				setFeedback(Component.translatable("msg.wavechat.removed", name), 0xFFAA00);
				this.rebuildWidgets();
			}).bounds(bx, by, colW, 20).build());
		}

		int navY = this.listTop + 4 * 22 + 4;
		if (pages > 1) {
			addRenderableWidget(Button.builder(Component.literal("◀"), b -> {
				this.page--;
				this.rebuildWidgets();
			}).bounds(x, navY, 30, 20).build());
			addRenderableWidget(Button.builder(Component.literal("▶"), b -> {
				this.page++;
				this.rebuildWidgets();
			}).bounds(x + 34, navY, 30, 20).build());
		}
		if (!added.isEmpty()) {
			addRenderableWidget(Button.builder(Component.translatable("option.wavechat.clear_list"), b -> {
				cfg.enabledNativeEmotes.clear();
				this.page = 0;
				setFeedback(Component.translatable("msg.wavechat.cleared"), 0xFFAA00);
				this.rebuildWidgets();
			}).bounds(x + w - 100, navY, 100, 20).build());
		}
	}

	private void addShortcode() {
		String raw = shortcodeBox.getValue().trim().toLowerCase(Locale.ROOT).replace(":", "");
		if (raw.isEmpty()) {
			return;
		}
		if (EmoteCatalog.discordHas(raw)) {
			boolean isNew = cfg.enabledNativeEmotes.add(raw);
			setFeedback(Component.translatable(
					isNew ? "msg.wavechat.added" : "msg.wavechat.already", raw), 0x55FF55);
			shortcodeBox.setValue("");
			this.rebuildWidgets();
		} else {
			setFeedback(Component.translatable("msg.wavechat.notfound", raw), 0xFF5555);
		}
	}

	private void setFeedback(Component text, int color) {
		this.feedback = text;
		// From 1.21.6 a colour without alpha is not drawn at all.
		this.feedbackColor = color | 0xFF000000;
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
		super.render(g, mouseX, mouseY, delta);
		g.drawCenteredString(this.font, this.title, this.width / 2, 12, 0xFFFFFFFF);

		if (tab == TAB_CHAT) {
			g.drawString(this.font, Component.translatable("option.wavechat.media_url"),
					this.width / 2 - 120, this.urlLabelY, 0xFFAAAAAA, false);
		}

		if (tab == TAB_SEND) {
			int x = this.width / 2 - 120;
			int y = this.sendHelpY;
			for (String key : new String[] {"wavechat.send.help1", "wavechat.send.help2"}) {
				g.drawString(this.font, Component.translatable(key), x, y, 0xFFAAAAAA, false);
				y += 11;
			}
		}

		if (tab == TAB_EMOTES) {
			int x = this.width / 2 - 120;
			Component header = Component.translatable("msg.wavechat.whitelist", cfg.enabledNativeEmotes.size());
			g.drawString(this.font, header, x, this.listTop - 11, 0xFFAAAAAA, false);
		}

		if (!this.feedback.getString().isEmpty()) {
			g.drawCenteredString(this.font, this.feedback, this.width / 2, this.height - 42, this.feedbackColor);
		}
	}

	@Override
	public void onClose() {
		cfg.save();
		if (this.minecraft != null) {
			this.minecraft.setScreen(parent);
		}
	}
}
