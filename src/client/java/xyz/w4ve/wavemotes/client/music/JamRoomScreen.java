package xyz.w4ve.wavemotes.client.music;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import xyz.w4ve.wavemotes.client.EmoteCatalog;
import xyz.w4ve.wavemotes.client.WaveChatScreen;
import xyz.w4ve.wavemotes.client.media.AnimatedEmotes;
import xyz.w4ve.wavemotes.client.media.ChatMedia;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * A jam from the inside: what is on, who is here, and a place to talk.
 *
 * <p>Naming a jam "metal" is only half of it. The half that makes it a place
 * rather than a playlist is being able to say something about the record that
 * just came on, to the people who are hearing it at the same second.
 *
 * <p>What is said here goes nowhere else: not to the game's chat, not across
 * the bridge to Discord, not to the other servers. It also does not last, which
 * is the same decision seen from the other side: this is talk about what is
 * playing now.
 */
public class JamRoomScreen extends Screen implements WaveChatScreen {

	private final Screen parent;
	private final String room;
	private EditBox input;
	private EditBox nameBox;
	private Button nameButton;
	private Component status = Component.empty();
	private int scroll;

	private static final int PANEL = 380;
	private static final int TOP = 30;
	private static final int HEAD = 44;
	private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm")
			.withZone(ZoneId.systemDefault());

	public JamRoomScreen(Screen parent, String room) {
		super(Component.translatable("wavechat.jams.room"));
		this.parent = parent;
		this.room = room;
	}

	@Override
	protected void init() {
		JamChat.watch(room);
		int x = this.width / 2 - PANEL / 2;

		// Naming lives behind a button rather than sitting there as a box: most
		// of the time a jam has a name already, or nobody wants to give it one.
		nameButton = addRenderableWidget(Button.builder(
						Component.translatable("wavechat.jams.name_it"), b -> toggleNaming())
				.bounds(x + PANEL - 74, TOP + 2, 74, 18).build());

		int bottom = this.height - 52;
		input = new EditBox(this.font, x, bottom, PANEL - 56, 20,
				Component.translatable("wavechat.jams.say"));
		input.setMaxLength(240);
		input.setHint(Component.translatable("wavechat.jams.say_hint"));
		addRenderableWidget(input);
		addRenderableWidget(Button.builder(Component.translatable("wavechat.dm.send"),
						b -> send())
				.bounds(x + PANEL - 52, bottom, 52, 20).build());
		setInitialFocus(input);

		addRenderableWidget(Button.builder(Component.translatable("wavechat.jams.back"),
						b -> this.minecraft.setScreen(new JamsScreen(parent)))
				.bounds(this.width / 2 - 154, this.height - 28, 100, 20).build());
		// Leaving is its own thing now that stopping the music does not do it:
		// you can be in a room without a note playing, and that is on purpose.
		Button leave = addRenderableWidget(Button.builder(
						Component.translatable("wavechat.jams.leave"), b -> {
							JamPresence.leave();
							MusicPlayer.stopByUser();
							this.minecraft.setScreen(new JamsScreen(parent));
						})
				.bounds(this.width / 2 - 50, this.height - 28, 100, 20)
				.tooltip(net.minecraft.client.gui.components.Tooltip.create(
						Component.translatable("wavechat.jams.leave_hint")))
				.build());
		leave.active = room.equals(JamPresence.room());
		addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
				.bounds(this.width / 2 + 54, this.height - 28, 100, 20).build());
	}

	/** Opens (or closes) the little box for naming the room. */
	private void toggleNaming() {
		if (nameBox != null) {
			JamChat.name(room, nameBox.getValue(),
					message -> this.status = Component.translatable(
							"wavechat.music.failed", message));
			removeWidget(nameBox);
			nameBox = null;
			nameButton.setMessage(Component.translatable("wavechat.jams.name_it"));
			return;
		}
		JamDirectory.Jam jam = JamDirectory.byKey(room);
		int x = this.width / 2 - PANEL / 2;
		nameBox = new EditBox(this.font, x + PANEL - 220, TOP + 2, 142, 18,
				Component.translatable("wavechat.jams.name_it"));
		nameBox.setMaxLength(24);
		nameBox.setHint(Component.translatable("wavechat.jams.name_hint"));
		if (jam != null && jam.named()) {
			nameBox.setValue(jam.name());
		}
		addRenderableWidget(nameBox);
		setInitialFocus(nameBox);
		nameButton.setMessage(Component.translatable("wavechat.jams.name_save"));
	}

	private void send() {
		String text = EmoteCatalog.expandChatShortcodes(input.getValue().strip());
		if (text.isEmpty()) {
			return;
		}
		JamChat.say(room, text, message -> this.status =
				xyz.w4ve.wavemotes.client.WaveOops.about(
						"CHAT", new java.io.IOException(message)));
		input.setValue("");
		scroll = 0;
	}

	@Override
	public boolean keyPressed(int key, int scancode, int modifiers) {
		if ((key == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER
				|| key == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER)) {
			if (nameBox != null && nameBox.isFocused()) {
				toggleNaming();
				return true;
			}
			if (input != null && input.isFocused()) {
				send();
				return true;
			}
		}
		return super.keyPressed(key, scancode, modifiers);
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
		JamChat.poll();
		// Being in the room IS reading it: the badge on the group list has to go
		// down while you are looking at what made it go up.
		JamChat.markRead(room);
		JamDirectory.refresh(8000);
		super.render(g, mouseX, mouseY, delta);
		int x = this.width / 2 - PANEL / 2;
		JamDirectory.Jam jam = JamDirectory.byKey(room);

		g.fill(x, TOP, x + PANEL, TOP + HEAD, 0x66000000);
		String title = jam == null
				? Component.translatable("wavechat.jams.ended").getString() : jam.label();
		g.drawString(this.font, this.font.plainSubstrByWidth(title, PANEL - 90),
				x + 6, TOP + 6, 0xFFFFFFFF, false);
		if (jam != null) {
			// What is playing sits under the name, because in a named room the
			// name is what you came for and the song is what is happening.
			String playing = jam.named() ? "♪ " + jam.title() : jam.artist();
			g.drawString(this.font, this.font.plainSubstrByWidth(playing, PANEL - 90),
					x + 6, TOP + 18, 0xFF9EE7F5, false);
			String people = String.join(", ", jam.listeners());
			g.drawString(this.font, this.font.plainSubstrByWidth(people, PANEL - 12),
					x + 6, TOP + 30, 0xFF888899, false);
		}

		int top = TOP + HEAD + 6;
		int bottom = this.height - 56;
		g.fill(x, top, x + PANEL, bottom, 0x40000000);

		List<JamChat.Line> lines = JamChat.lines();
		if (lines.isEmpty()) {
			g.drawString(this.font, Component.translatable("wavechat.jams.chat_empty"),
					x + 6, top + 6, 0xFF777777, false);
		}
		// Painted upwards from the newest, the same as the private messages: the
		// line you care about is the last one, so it is the one that gets the
		// space it needs.
		int y = bottom - 4;
		for (int i = lines.size() - 1 - scroll; i >= 0 && y > top; i--) {
			JamChat.Line line = lines.get(i);
			Component body = ChatMedia.expandEmotes(Component.literal(line.text()));
			List<FormattedCharSequence> wrapped = this.font.split(body, PANEL - 16);
			int height = 11 + wrapped.size() * 10;
			y -= height;
			if (y < top) {
				break;
			}
			g.drawString(this.font, line.who() + "  " + CLOCK.format(
							Instant.ofEpochMilli(line.at())),
					x + 6, y, 0xFF8ED8FF, false);
			int lineY = y + 11;
			for (FormattedCharSequence piece : wrapped) {
				int drawn = AnimatedEmotes.draw(g, this.font, piece, x + 6, lineY, 0xFFFFFFFF);
				if (drawn < 0) {
					g.drawString(this.font, piece, x + 6, lineY, 0xFFFFFFFF, false);
				}
				lineY += 10;
			}
			y -= 2;
		}

		if (!status.getString().isEmpty()) {
			g.drawString(this.font, this.font.plainSubstrByWidth(status.getString(), PANEL),
					x, this.height - 40, 0xFFFFAA55, true);
		}
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double amountX, double amountY) {
		int max = Math.max(0, JamChat.lines().size() - 1);
		scroll = Math.max(0, Math.min(max, scroll + (int) Math.signum(amountY)));
		return true;
	}

	@Override
	public void onClose() {
		this.minecraft.setScreen(parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
