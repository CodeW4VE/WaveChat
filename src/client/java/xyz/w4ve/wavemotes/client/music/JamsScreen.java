package xyz.w4ve.wavemotes.client.music;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import xyz.w4ve.wavemotes.client.WaveChatScreen;
import xyz.w4ve.wavemotes.client.WaveChatTabs;

import java.util.List;

/**
 * Who is listening to what, right now, and the way into any of it.
 *
 * <p>Asked for in as many words: if A and B are listening to one thing and C and
 * D to another, E should be able to pick which one to join. So the unit here is
 * not a person and not a song, it is a <b>jam</b>: a track and the second it
 * started at. The server groups them; joining one is exactly what pressing the
 * button on an invitation in the chat does, because it is the same two numbers.
 *
 * <p>A jam with no name is not a room: nothing to create, nothing to leave and
 * nobody to let in, you are simply on the list while you are listening. Giving
 * one a name is what turns it into a place, and the difference is worth stating
 * because it changes the rules: a named jam <b>survives the song changing</b>
 * and does not swallow whoever happens to be playing the same track. Otherwise
 * a channel called "metal" would be a channel about one metal song.
 */
public class JamsScreen extends Screen implements WaveChatScreen {

	private final Screen parent;
	private int scroll;
	private Component status = Component.empty();

	/**
	 * Which list is showing.
	 *
	 * <p>Two different questions, and mixing them would answer neither: <b>Now</b>
	 * is what is happening this second, anonymous jams included, and <b>Groups</b>
	 * is the places that are yours whether or not anybody is in them. A group with
	 * Hugo and Pyra is worth seeing on a Tuesday when nobody is listening.
	 */
	private enum Side { NOW, GROUPS }

	private static Side lastSide = Side.NOW;
	private Side side = lastSide;

	private static final int PANEL = 340;
	/** Under the tab row of its own, which sits under the tabs at the top. */
	private static final int LIST_TOP = 74;
	private static final int ROW = 34;
	/** Old enough to ask again. The heartbeat behind it is every fifteen seconds. */
	private static final long STALE_MILLIS = 8_000;

	public JamsScreen(Screen parent) {
		super(Component.translatable("wavechat.jams.title"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		WaveChatTabs.add(this, WaveChatTabs.Tab.JAMS, parent, this::addRenderableWidget);
		// Your own jam has a way in that is not "find yourself in the list": when
		// music is on you are already in one, named or not, and naming it is how
		// it becomes a place.
		int half = (PANEL - 4) / 2;
		int x = this.width / 2 - PANEL / 2;
		addRenderableWidget(Button.builder(Component.translatable("wavechat.jams.now"),
						b -> switchTo(Side.NOW))
				.bounds(x, LIST_TOP - 24, half, 20).build()).active = side != Side.NOW;
		addRenderableWidget(Button.builder(Component.translatable("wavechat.jams.mine_tab"),
						b -> switchTo(Side.GROUPS))
				.bounds(x + half + 4, LIST_TOP - 26, PANEL - half - 4, 20)
				.tooltip(net.minecraft.client.gui.components.Tooltip.create(
						Component.translatable("wavechat.jams.mine_tab_hint")))
				.build()).active = side != Side.GROUPS;

		boolean inOne = !JamPresence.room().isEmpty();
		boolean named = !JamPresence.roomName().isEmpty();
		// "Create" and "mine" are the same button because they are the same
		// thing: putting music on already makes a jam, and naming it is what
		// turns it into a group you can invite people to and come back to.
		Button mine = addRenderableWidget(Button.builder(
						Component.translatable(named
								? "wavechat.jams.mine" : "wavechat.jams.create"),
						b -> this.minecraft.setScreen(
								new JamRoomScreen(parent, JamPresence.room())))
				.bounds(this.width / 2 - 154, this.height - 28, 100, 20)
				.tooltip(net.minecraft.client.gui.components.Tooltip.create(
						Component.translatable(inOne
								? "wavechat.jams.create_hint"
								: "wavechat.jams.create_needs_music")))
				.build());
		mine.active = inOne;
		addRenderableWidget(Button.builder(Component.translatable("wavechat.jams.refresh"),
						b -> JamDirectory.reload())
				.bounds(this.width / 2 - 50, this.height - 28, 100, 20).build());
		addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
				.bounds(this.width / 2 + 54, this.height - 28, 100, 20).build());
		JamDirectory.reload();
		JamDirectory.reloadGroups(me());
	}

	private void switchTo(Side next) {
		side = next;
		lastSide = next;
		scroll = 0;
		status = Component.empty();
		rebuildWidgets();
	}

	/** Whose groups these are. */
	private static String me() {
		var user = net.minecraft.client.Minecraft.getInstance().getUser();
		return user == null ? "" : user.getName();
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
		if (side == Side.GROUPS) {
			JamDirectory.refreshGroups(me(), STALE_MILLIS);
			super.render(g, mouseX, mouseY, delta);
			renderGroups(g, mouseX, mouseY);
			return;
		}
		JamDirectory.refresh(STALE_MILLIS);
		super.render(g, mouseX, mouseY, delta);
		int x = this.width / 2 - PANEL / 2;
		List<JamDirectory.Jam> jams = JamDirectory.jams();

		if (jams.isEmpty()) {
			Component empty = JamDirectory.error().isEmpty()
					? Component.translatable("wavechat.jams.nobody")
					: Component.translatable("wavechat.music.failed", JamDirectory.error());
			g.drawCenteredString(this.font, empty, this.width / 2, LIST_TOP + 20, 0xFF888888);
			return;
		}

		int rows = Math.min(visibleRows(), jams.size() - scroll);
		for (int i = 0; i < rows; i++) {
			JamDirectory.Jam jam = jams.get(scroll + i);
			int y = LIST_TOP + i * ROW;
			boolean hovered = mouseX >= x && mouseX <= x + PANEL && mouseY >= y
					&& mouseY < y + ROW - 4;
			g.fill(x, y, x + PANEL, y + ROW - 4, hovered ? 0x60FFFFFF : 0x40000000);

			int textX = x + 6;
			if (jam.artUrl() != null) {
				AlbumArt.request(jam.artUrl());
				AlbumArt.pump();
				var cover = AlbumArt.get(jam.artUrl());
				if (cover != null) {
					AlbumArt.draw(g, cover, x + 5, y + 5, 20, 20);
					textX = x + 30;
				}
			}
			int width = PANEL - (textX - x) - 60;
			// A named room says its name; an anonymous one is only ever "whatever
			// is playing", because that is genuinely all it is.
			g.drawString(this.font, this.font.plainSubstrByWidth(
							jam.named() ? "# " + jam.name() : jam.title(), width),
					textX, y + 4, jam.named() ? 0xFFFFDD88 : 0xFFFFFFFF, false);
			String people = String.join(", ", jam.listeners());
			String under = jam.named()
					? "♪ " + jam.title() + (people.isEmpty() ? "" : "  ·  " + people)
					: people.isEmpty() ? jam.artist() : people;
			g.drawString(this.font, this.font.plainSubstrByWidth(under, width),
					textX, y + 16, 0xFF8ED8FF, false);

			// Your own jam is not something to join: you are in it. What it needs
			// is a way in to name it and to read what is being said.
			boolean mine = jam.key().equals(JamPresence.room());
			Component join = Component.translatable(mine
					? (jam.named() ? "wavechat.jams.open" : "wavechat.jams.name_it")
					: "wavechat.jams.join");
			int joinW = this.font.width(join) + 10;
			int joinX = x + PANEL - joinW - 5;
			boolean overJoin = mouseX >= joinX && mouseX < joinX + joinW
					&& mouseY >= y + 7 && mouseY < y + 23;
			g.fill(joinX, y + 7, joinX + joinW, y + 23, overJoin
					? (mine ? 0xFF7563B8 : 0xFF3E6E7A) : mine ? 0xFF4E416F : 0xFF2A4A52);
			g.drawString(this.font, join, joinX + 5, y + 11,
					overJoin ? 0xFFFFFFFF : mine ? 0xFFD5B8FF : 0xFF9EE7F5, false);
		}

		if (!status.getString().isEmpty()) {
			g.drawString(this.font, this.font.plainSubstrByWidth(status.getString(), PANEL),
					x, this.height - 44, 0xFFFFAA55, true);
		}
	}

	/** The places that are yours, awake or asleep. */
	private void renderGroups(GuiGraphics g, int mouseX, int mouseY) {
		int x = this.width / 2 - PANEL / 2;
		List<JamDirectory.Group> groups = JamDirectory.groups();
		if (groups.isEmpty()) {
			g.drawCenteredString(this.font,
					Component.translatable("wavechat.jams.no_groups"),
					this.width / 2, LIST_TOP + 20, 0xFF888888);
			return;
		}
		int rows = Math.min(visibleRows(), groups.size() - scroll);
		for (int i = 0; i < rows; i++) {
			JamDirectory.Group group = groups.get(scroll + i);
			int y = LIST_TOP + i * ROW;
			boolean hovered = mouseX >= x && mouseX <= x + PANEL && mouseY >= y
					&& mouseY < y + ROW - 4;
			g.fill(x, y, x + PANEL, y + ROW - 4, hovered ? 0x60FFFFFF : 0x40000000);

			// A group with people in it right now is the one you want to see: it
			// says so in colour and by saying what is playing.
			String name = "# " + group.name()
					+ (group.unread() > 0 ? "  (" + group.unread() + ")" : "");
			g.drawString(this.font, this.font.plainSubstrByWidth(name, PANEL - 70),
					x + 6, y + 4, group.unread() > 0 ? 0xFFFFD866
							: group.live() ? 0xFFFFDD88 : 0xFFBBBBBB, false);
			String under = group.live()
					? "♪ " + group.title() + "  ·  " + String.join(", ", group.here())
					: String.join(", ", group.members());
			g.drawString(this.font, this.font.plainSubstrByWidth(under, PANEL - 70),
					x + 6, y + 16, group.live() ? 0xFF8ED8FF : 0xFF777788, false);

			Component enter = Component.translatable(group.live()
					? "wavechat.jams.join" : "wavechat.jams.open");
			int width = this.font.width(enter) + 10;
			int at = x + PANEL - width - 5;
			boolean over = mouseX >= at && mouseX < at + width
					&& mouseY >= y + 7 && mouseY < y + 23;
			g.fill(at, y + 7, at + width, y + 23, over ? 0xFF7563B8 : 0xFF4E416F);
			g.drawString(this.font, enter, at + 5, y + 11,
					over ? 0xFFFFFFFF : 0xFFD5B8FF, false);
		}
	}

	private int visibleRows() {
		return Math.max(1, (this.height - LIST_TOP - 40) / ROW);
	}

	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		int x = this.width / 2 - PANEL / 2;
		if (side == Side.GROUPS) {
			List<JamDirectory.Group> groups = JamDirectory.groups();
			if (button == 0 && mouseX >= x && mouseX <= x + PANEL && mouseY >= LIST_TOP) {
				int index = scroll + (int) ((mouseY - LIST_TOP) / ROW);
				if (index >= 0 && index < groups.size()) {
					enter(groups.get(index));
					return true;
				}
			}
			return super.mouseClicked(mouseX, mouseY, button);
		}
		List<JamDirectory.Jam> jams = JamDirectory.jams();
		if (button == 0 && mouseX >= x && mouseX <= x + PANEL && mouseY >= LIST_TOP) {
			int index = scroll + (int) ((mouseY - LIST_TOP) / ROW);
			if (index >= 0 && index < jams.size()) {
				// The whole row joins, not only the button: the button is there to
				// say that pressing does something, and having to hit it exactly
				// would be a worse version of the same click.
				JamDirectory.Jam jam = jams.get(index);
				if (jam.key().equals(JamPresence.room())) {
					// Already in it. Opening it is the only thing left to do, and
					// "joining" what you are already in would restart your own song.
					this.minecraft.setScreen(new JamRoomScreen(parent, jam.key()));
					return true;
				}
				this.status = Component.translatable("wavechat.jams.joining_with",
						jam.listeners().isEmpty() ? jam.label()
								: String.join(", ", jam.listeners()));
				// Two things, and both are needed: the music starts, and this
				// client starts saying it belongs to that room. With only the
				// first it would be dropped back into whatever anonymous jam
				// happens to match the song and fall out of the room at once.
				JamPresence.enter(jam.key());
				JamInvite.join(jam.id(), jam.epoch(), message -> this.status = message);
				this.minecraft.setScreen(new JamRoomScreen(parent, jam.key()));
				return true;
			}
		}
		return super.mouseClicked(mouseX, mouseY, button);
	}

	/**
	 * Goes into a group, waking it up if it was asleep.
	 *
	 * <p>Two different things depending on whether anybody is there: if somebody
	 * is, you join what they are playing; if nobody is, you simply walk in and the
	 * chat is there waiting. Either way the beat starts carrying the room key,
	 * which is what puts you in it as far as everyone else is concerned.
	 */
	private void enter(JamDirectory.Group group) {
		JamPresence.enter(group.key());
		if (group.live()) {
			JamDirectory.Jam live = JamDirectory.byKey(group.key());
			if (live != null) {
				JamInvite.join(live.id(), live.epoch(), message -> this.status = message);
			}
		}
		this.minecraft.setScreen(new JamRoomScreen(parent, group.key()));
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double amountX, double amountY) {
		if (side == Side.GROUPS) {
			int max = Math.max(0, JamDirectory.groups().size() - visibleRows());
			scroll = Math.max(0, Math.min(max, scroll - (int) Math.signum(amountY)));
			return true;
		}
		int max = Math.max(0, JamDirectory.jams().size() - visibleRows());
		scroll = Math.max(0, Math.min(max, scroll - (int) Math.signum(amountY)));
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
