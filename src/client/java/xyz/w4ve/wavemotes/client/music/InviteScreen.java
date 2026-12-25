package xyz.w4ve.wavemotes.client.music;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import xyz.w4ve.wavemotes.client.WaveChatScope;
import xyz.w4ve.wavemotes.client.dm.DirectMessages;
import xyz.w4ve.wavemotes.client.dm.PlayerFaces;
import xyz.w4ve.wavemotes.client.hub.Hubs;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Who to listen with: the people already here, and everybody you could ask.
 *
 * <p>Before this, "Invite" left a {@code [jam:...]} line in the chat bar and the
 * rest was up to you: send it, or work out that you were supposed to. Asked for
 * on 7-dic because it was not obvious. Now it is a list of people with a button
 * each, and pressing it sends the invitation to that one person, so it reaches
 * whoever you meant and nobody else gets a line in their chat.
 *
 * <p>How it travels follows what a whisper does on this server: where WaveChat
 * runs private messages it is a private message (it reaches a friend on another
 * server too); elsewhere it is the server's own {@code /msg}, which everybody
 * reads, mod or not, and the mod turns into a button. The public chat is still
 * there at the bottom, for "anyone want to listen?".
 *
 * <p>The top of the screen answers the other half of the same request: who is
 * already listening with you.
 */
public class InviteScreen extends Screen {

	private final Screen parent;

	private static final int PANEL = 300;
	private static final int ROW = 26;
	private static final int SEARCH_TOP = 58;
	private static final int LIST_TOP = SEARCH_TOP + 24;
	/** Who is online changes while the screen is open; this often is plenty. */
	private static final long REFRESH_MILLIS = 1_000;

	private enum Sent { SENDING, SENT, FAILED }

	/** Somebody to invite. {@code here}: on this server right now. */
	private record Person(String uuid, String name, boolean here, String server) {}

	/** By clean UUID, so it survives the list being rebuilt every second. */
	private final Map<String, Sent> sent = new HashMap<>();
	private List<Person> people = List.of();
	private long builtAt;
	private int scroll;
	private EditBox search;

	public InviteScreen(Screen parent) {
		super(Component.translatable("wavechat.invite.title"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		int x = this.width / 2 - PANEL / 2;
		String query = search == null ? "" : search.getValue();
		search = new EditBox(this.font, x, SEARCH_TOP, PANEL, 18,
				Component.translatable("wavechat.invite.search"));
		search.setHint(Component.translatable("wavechat.invite.search"));
		search.setValue(query);
		search.setResponder(value -> scroll = 0);
		addRenderableWidget(search);

		int half = (PANEL - 4) / 2;
		Button toChat = addRenderableWidget(Button.builder(
						Component.translatable("wavechat.invite.public"), b -> toPublicChat())
				.bounds(x, this.height - 28, half, 20)
				.tooltip(net.minecraft.client.gui.components.Tooltip.create(
						Component.translatable("wavechat.music.invite_tip")))
				.build());
		toChat.active = canInvite();
		addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
				.bounds(x + half + 4, this.height - 28, PANEL - half - 4, 20).build());
		builtAt = 0;
	}

	/** Something is playing that somebody else can put on too. */
	static boolean canInvite() {
		Track track = MusicPlayer.track();
		return track != null && MusicPlayer.isPlaying() && !track.local();
	}

	/** Private messages through WaveChat, here and now. */
	private static boolean viaWaveChat() {
		return WaveChatScope.active() && Hubs.can("dm");
	}

	private static String clean(String uuid) {
		return uuid == null ? "" : uuid.replace("-", "").trim().toLowerCase(Locale.ROOT);
	}

	/**
	 * Everyone worth listing: this server first, then friends who are online
	 * somewhere else. Not you, and not whoever is already listening with you:
	 * those are at the top, and inviting them would be a message for nothing.
	 */
	private List<Person> collect() {
		var mc = this.minecraft;
		String me = mc.getUser() == null ? "" : mc.getUser().getName();
		var with = new java.util.HashSet<String>();
		for (String name : JamPresence.listeners()) with.add(name.toLowerCase(Locale.ROOT));
		Map<String, Person> out = new LinkedHashMap<>();
		if (mc.getConnection() != null) {
			for (var info : mc.getConnection().getOnlinePlayers()) {
				String name = info.getProfile().getName();
				if (name == null || name.isBlank() || name.equalsIgnoreCase(me)
						|| with.contains(name.toLowerCase(Locale.ROOT))) continue;
				String uuid = clean(info.getProfile().getId().toString());
				out.put(uuid, new Person(uuid, name, true, ""));
			}
		}
		// A friend on another server can only be reached by a private message.
		if (viaWaveChat()) {
			for (var friend : DirectMessages.friends()) {
				String uuid = clean(friend.uuid());
				if (!friend.online() || out.containsKey(uuid) || friend.name().equalsIgnoreCase(me)
						|| with.contains(friend.name().toLowerCase(Locale.ROOT))) continue;
				out.put(uuid, new Person(uuid, friend.name(), false,
						friend.serverName() == null ? "" : friend.serverName()));
			}
		}
		List<Person> list = new ArrayList<>(out.values());
		list.sort((a, b) -> a.here() != b.here() ? (a.here() ? -1 : 1)
				: a.name().compareToIgnoreCase(b.name()));
		return list;
	}

	private List<Person> shown() {
		long now = System.currentTimeMillis();
		if (now - builtAt > REFRESH_MILLIS) {
			people = collect();
			builtAt = now;
		}
		String query = search == null ? "" : search.getValue().trim().toLowerCase(Locale.ROOT);
		if (query.isEmpty()) return people;
		return people.stream()
				.filter(p -> p.name().toLowerCase(Locale.ROOT).contains(query)).toList();
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		JamDirectory.refresh(8_000);
		super.render(graphics, mouseX, mouseY, delta);
		int x = this.width / 2 - PANEL / 2;
		graphics.drawCenteredString(this.font, this.title, this.width / 2, 10, 0xFFFFFFFF);

		Track track = MusicPlayer.track();
		Component what = canInvite()
				? Component.literal("♪ " + track.title())
				: Component.translatable(track != null && track.local()
						? "wavechat.music.local_only" : "wavechat.invite.needs_music");
		graphics.drawCenteredString(this.font,
				this.font.plainSubstrByWidth(what.getString(), PANEL),
				this.width / 2, 24, canInvite() ? 0xFF8ED8FF : 0xFFFFAA55);

		// Who is already here. The whole list: the record in the corner only has
		// room for two names, and this is where to come to see all of them.
		List<String> with = JamPresence.listeners();
		String withText = with.isEmpty()
				? Component.translatable("wavechat.invite.with_nobody").getString()
				: Component.translatable("wavechat.invite.with", String.join(", ", with)).getString();
		String withShown = this.font.plainSubstrByWidth(withText, PANEL);
		graphics.drawCenteredString(this.font, withShown, this.width / 2, 40,
				with.isEmpty() ? 0xFF777788 : 0xFF77DD99);
		if (!withShown.equals(withText) && mouseY >= 38 && mouseY < 50
				&& Math.abs(mouseX - this.width / 2) <= this.font.width(withShown) / 2) {
			setTooltipForNextRenderPass(Component.literal(String.join("\n", with)));
		}

		List<Person> list = shown();
		if (list.isEmpty()) {
			Component empty = Component.translatable(people.isEmpty()
					? "wavechat.invite.nobody" : "wavechat.invite.no_match");
			graphics.drawCenteredString(this.font, empty, this.width / 2, LIST_TOP + 14, 0xFF888888);
			return;
		}
		scroll = Math.max(0, Math.min(scroll, list.size() - visibleRows()));
		int rows = Math.min(visibleRows(), list.size() - scroll);
		for (int i = 0; i < rows; i++) {
			Person person = list.get(scroll + i);
			int y = LIST_TOP + i * ROW;
			boolean hovered = canInvite() && mouseX >= x && mouseX <= x + PANEL
					&& mouseY >= y && mouseY < y + ROW - 2;
			graphics.fill(x, y, x + PANEL, y + ROW - 2, hovered ? 0x60FFFFFF : 0x40000000);
			PlayerFaces.draw(graphics, person.uuid(), person.name(), x + 4, y + 4, 16);

			Component pill = pill(person);
			int pillW = this.font.width(pill) + 10;
			int pillX = x + PANEL - pillW - 4;
			int textW = pillX - (x + 26) - 4;
			graphics.drawString(this.font, this.font.plainSubstrByWidth(person.name(), textW),
					x + 26, y + 3, 0xFFFFFFFF, false);
			// What they are up to: whether they are here, and if they already have
			// something on, what, so you know you are asking them to switch.
			JamDirectory.Jam theirs = JamDirectory.listeningTo(person.name());
			String under = theirs != null
					? "♪ " + (theirs.named() ? "# " + theirs.name() : theirs.title())
					: Component.translatable(person.here() ? "wavechat.invite.here"
							: person.server().isEmpty() ? "wavechat.invite.friend"
							: "wavechat.invite.friend_on", person.server()).getString();
			graphics.drawString(this.font, this.font.plainSubstrByWidth(under, textW),
					x + 26, y + 13, theirs != null ? 0xFF8ED8FF : 0xFF8888AA, false);

			Sent state = sent.get(person.uuid());
			int fill = state == Sent.SENT ? 0xFF2F5A3A : state == Sent.FAILED ? 0xFF6A3A2A
					: !canInvite() ? 0xFF2A2A33 : hovered ? 0xFF3E6E7A : 0xFF2A4A52;
			int color = state == Sent.SENT ? 0xFF8EF5A8 : state == Sent.FAILED ? 0xFFFFAA77
					: !canInvite() ? 0xFF666677 : hovered ? 0xFFFFFFFF : 0xFF9EE7F5;
			graphics.fill(pillX, y + 4, pillX + pillW, y + ROW - 6, fill);
			graphics.drawString(this.font, pill, pillX + 5, y + 8, color, false);
		}
	}

	private Component pill(Person person) {
		Sent state = sent.get(person.uuid());
		if (state == Sent.SENDING) return Component.translatable("wavechat.invite.sending");
		if (state == Sent.SENT) return Component.translatable("wavechat.invite.sent");
		if (state == Sent.FAILED) return Component.translatable("wavechat.invite.failed");
		return Component.translatable("wavechat.music.invite");
	}

	private int visibleRows() {
		return Math.max(1, (this.height - LIST_TOP - 36) / ROW);
	}

	/**
	 * Sends the invitation to one person.
	 *
	 * <p>Pressing again after it went is allowed on purpose: if they missed it,
	 * asking twice is what you would do in person. Only a send already on its
	 * way is not repeated.
	 */
	private void invite(Person person) {
		if (!canInvite() || sent.get(person.uuid()) == Sent.SENDING) return;
		String line = JamInvite.compose(MusicPlayer.track());
		if (line.isEmpty()) return;
		if (viaWaveChat()) {
			sent.put(person.uuid(), Sent.SENDING);
			DirectMessages.send(person.uuid(), person.name(), line).thenAccept(ok ->
					this.minecraft.execute(() -> sent.put(person.uuid(), ok ? Sent.SENT : Sent.FAILED)));
			return;
		}
		var connection = this.minecraft.getConnection();
		if (connection == null || !person.here()) {
			sent.put(person.uuid(), Sent.FAILED);
			return;
		}
		connection.sendCommand("msg " + person.name() + " " + line);
		sent.put(person.uuid(), Sent.SENT);
	}

	/** The way it always worked: the line in the chat bar, for anyone. */
	private void toPublicChat() {
		if (!canInvite()) return;
		String line = JamInvite.compose(MusicPlayer.track());
		if (line.isEmpty()) return;
		this.minecraft.setScreen(new net.minecraft.client.gui.screens.ChatScreen(line));
	}

	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		int x = this.width / 2 - PANEL / 2;
		if (button == 0 && canInvite() && mouseX >= x && mouseX <= x + PANEL
				&& mouseY >= LIST_TOP && mouseY < LIST_TOP + visibleRows() * ROW) {
			// The whole row invites, as in the list of jams: the pill says that
			// pressing does something, and having to hit it exactly would be a
			// worse version of the same click.
			List<Person> list = shown();
			int index = scroll + (int) ((mouseY - LIST_TOP) / ROW);
			if (index >= 0 && index < list.size()) {
				invite(list.get(index));
				return true;
			}
		}
		return super.mouseClicked(mouseX, mouseY, button);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double amountX, double amountY) {
		int max = Math.max(0, shown().size() - visibleRows());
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
