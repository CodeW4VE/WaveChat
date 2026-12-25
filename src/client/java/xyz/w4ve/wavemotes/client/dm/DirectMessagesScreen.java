package xyz.w4ve.wavemotes.client.dm;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CommandSuggestions;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import xyz.w4ve.wavemotes.client.WaveChatScreen;
import xyz.w4ve.wavemotes.client.WaveChatTabs;
import xyz.w4ve.wavemotes.client.EmoteCatalog;
import xyz.w4ve.wavemotes.client.media.AnimatedEmotes;
import xyz.w4ve.wavemotes.client.media.ChatMedia;
import xyz.w4ve.wavemotes.client.media.MediaStore;
import xyz.w4ve.wavemotes.client.music.JamDirectory;
import xyz.w4ve.wavemotes.client.music.JamInvite;
import xyz.w4ve.wavemotes.client.music.MusicPlayer;
import xyz.w4ve.wavemotes.client.reply.EmotePicker;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/** Bandeja de DMs separada del chat publico, estilo panel de mensajeria. */
public class DirectMessagesScreen extends Screen implements WaveChatScreen {
	private static final int TOP = 34;
	private static final int BOTTOM = 34;
	private static final int CONTACT_W = 150;
	private static final int CONTACT_H = 29;
	/** Head size in the list. 16 is what vanilla uses in the tab list. */
	private static final int FACE = 16;
	private static final int CONVERSATION_TOP = TOP + 37;
	private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm")
			.withZone(ZoneId.systemDefault());
	private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy")
			.withZone(ZoneId.systemDefault());
	/** How close two messages from the same player have to be to share a header. */
	private static final long GROUP_WINDOW_MS = 5L * 60L * 1000L;
	private static final int DAY_DIVIDER_H = 14;

	private final Screen parent;
	private String targetUuid;
	private String targetName;
	private EditBox input;
    private final java.util.Map<String,String> drafts=new java.util.HashMap<>();
	private Button sendButton;
	private Button inviteButton;
	private Button emoteButton;
	private CommandSuggestions suggestions;
	private EmotePicker emotePicker;
	private int messageScroll;
    private long newestVisibleId;
	private int contactScroll;
	private final AtomicBoolean sending = new AtomicBoolean();
	private final AtomicBoolean socialAction = new AtomicBoolean();
	/**
	 * Where the "listen along" buttons ended up on screen.
	 *
	 * <p>Rebuilt on every frame and read by the click, which is how the social
	 * button next to it already works: the conversation is painted by hand, so
	 * anything clickable inside it has to remember where it was drawn.
	 */
	private final List<JamHit> jamHits = new ArrayList<>();

	private record JamHit(int x, int y, int width, int height, String id, long epoch) {
		boolean covers(double mouseX, double mouseY) {
			return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
		}
	}

	private record SidebarContact(String uuid, String name, Component subtitle,
			long created, int unread, DirectMessages.FriendState state, boolean online) {}

	public DirectMessagesScreen(Screen parent) {
		this(parent, null, null);
	}

	public DirectMessagesScreen(Screen parent, String targetUuid, String targetName) {
		super(Component.translatable("screen.wavechat.dms"));
		this.parent = parent;
		this.targetUuid = normalizeUuid(targetUuid);
		this.targetName = cleanName(targetName);
	}

	@Override
	protected void init() {
        String draft=input==null?drafts.getOrDefault(targetUuid,""):input.getValue();
		WaveChatTabs.add(this, WaveChatTabs.Tab.MESSAGES, parent, this::addRenderableWidget);
		int x = CONTACT_W + 12;
		int y = this.height - BOTTOM + 5;
		int sendW = 64;
		int emoteW = 24;
		int emoteX = this.width - sendW - 10 - emoteW;
		input = new EditBox(this.font, x, y, Math.max(40, emoteX - x - 4), 20,
				Component.translatable("wavechat.dm.input"));
		input.setMaxLength(500);
		input.setHint(Component.translatable("wavechat.dm.hint"));
        input.setValue(draft);
		addRenderableWidget(input);
		emoteButton = addRenderableWidget(Button.builder(Component.literal(":)"), b -> {
			emotePicker = emotePicker == null
					? new EmotePicker(Math.max(2, emoteX + emoteW - EmotePicker.WIDTH),
							y - 2 - EmotePicker.HEIGHT)
					: null;
		}).bounds(emoteX, y, emoteW, 20).build());
		sendButton = addRenderableWidget(Button.builder(
				Component.translatable("wavechat.dm.send"), b -> send())
				.bounds(this.width - sendW - 6, y, sendW, 20).build());
		// Inviting somebody to listen is a thing you think of while talking to
		// them, so it belongs here and not only in the music screen.
		int inviteW = Math.min(120, Math.max(70,
				this.font.width(Component.translatable("wavechat.music.invite_person")) + 12));
		inviteButton = addRenderableWidget(Button.builder(
						Component.translatable("wavechat.music.invite_person"),
						b -> inviteToListen())
				.bounds(socialActionX() - inviteW - 4, TOP + 5, inviteW, 19)
				.tooltip(net.minecraft.client.gui.components.Tooltip.create(
						Component.translatable("wavechat.music.invite_person_hint")))
				.build());
		// Only with a player in a world: CommandSuggestions reads the player to
		// know what it may suggest, and reaching this screen from the title menu
		// used to crash the game right here. Everything that touches it already
		// checks for null, because it is built after the widgets either way.
		if (this.minecraft.player != null) {
			suggestions = new CommandSuggestions(this.minecraft, this, input, this.font,
					false, false, 1, 8, false, 0xD0100018);
			suggestions.setAllowHiding(false);
			input.setResponder(value -> {
				suggestions.setAllowSuggestions(true);
				suggestions.updateCommandInfo();
			});
			suggestions.updateCommandInfo();
		}

		if (targetUuid == null) {
			List<SidebarContact> contacts = visibleContacts();
			if (!contacts.isEmpty()) {
				select(contacts.get(0).uuid(), contacts.get(0).name());
			}
		}
		updateInputState();
		if (targetUuid != null) {
			setInitialFocus(input);
			DirectMessages.markRead(targetUuid);
		}
		DirectMessages.syncNow();
	}

	private void send() {
		if (targetUuid == null || sending.get()) {
			return;
		}
		String typedBefore=input.getValue();String sentTarget=targetUuid;
        String body = EmoteCatalog.expandChatShortcodes(typedBefore.strip());
		if (body.isEmpty() || !sending.compareAndSet(false, true)) {
			return;
		}
		updateInputState();
		DirectMessages.send(targetUuid, targetName, body).thenAccept(ok ->
				this.minecraft.execute(() -> {
					sending.set(false);
					if (ok) {
                        drafts.remove(sentTarget);
                        if(java.util.Objects.equals(targetUuid,sentTarget)&&input.getValue().equals(typedBefore))input.setValue("");
						if(java.util.Objects.equals(targetUuid,sentTarget)){messageScroll=0;newestVisibleId=0;}
					}
					updateInputState();
				}));
	}

	private void updateInputState() {
		boolean active = targetUuid != null && !sending.get();
		if (input != null) {
			input.setEditable(active);
		}
		if (sendButton != null) {
			sendButton.active = active;
		}
		if (inviteButton != null) {
			// One button, two jobs, decided by who has music on. If they are
			// listening you join them; if you are, you invite them. Two buttons
			// where only ever one of them can be pressed would be one too many.
			boolean theyAre = targetUuid != null && JamDirectory.listeningTo(targetName) != null;
			boolean iAm = MusicPlayer.isPlaying() && MusicPlayer.track() != null;
			inviteButton.setMessage(Component.translatable(theyAre
					? "wavechat.music.join_them" : "wavechat.music.invite_person"));
			inviteButton.setTooltip(net.minecraft.client.gui.components.Tooltip.create(
					Component.translatable(theyAre
							? "wavechat.music.join_them_hint"
							: "wavechat.music.invite_person_hint")));
			inviteButton.active = active && (theyAre || iAm);
		}
	}

	/**
	 * Sends "listen to this with me" as a message.
	 *
	 * <p>It goes straight out, unlike the one in the music screen, which leaves
	 * the line in the chat bar to be typed around. Here there is a person on the
	 * other side and a conversation to put it in: stopping to let somebody edit a
	 * message they are already writing to that same person would be a step for
	 * nothing.
	 */
	private void inviteToListen() {
		if (targetUuid == null || sending.get()) {
			return;
		}
		JamDirectory.Jam theirs = JamDirectory.listeningTo(targetName);
		if (theirs != null) {
			// They already have something on: joining it is the point, and nobody
			// needs a message sent about it.
			JamInvite.join(theirs.id(), theirs.epoch(), message -> { });
			return;
		}
		if (!MusicPlayer.isPlaying()) {
			return;
		}
		String line = JamInvite.compose(MusicPlayer.track());
		if (line.isEmpty() || !sending.compareAndSet(false, true)) {
			return;
		}
		updateInputState();
		DirectMessages.send(targetUuid, targetName, line).thenAccept(ok ->
				this.minecraft.execute(() -> {
					sending.set(false);
					messageScroll = 0;newestVisibleId=0;
					updateInputState();
				}));
	}

	private void select(String uuid, String name) {
        if(input!=null&&targetUuid!=null)drafts.put(targetUuid,input.getValue());
		targetUuid = normalizeUuid(uuid);
		targetName = cleanName(name);
        if(input!=null)input.setValue(drafts.getOrDefault(targetUuid,""));
		messageScroll = 0;newestVisibleId=0;
		if (targetUuid != null) {
			DirectMessages.markRead(targetUuid);
		}
		updateInputState();
	}

	private List<SidebarContact> visibleContacts() {
		Map<String, SidebarContact> result = new LinkedHashMap<>();
		for (DirectMessages.Contact contact : DirectMessages.contacts()) {
			String preview = contact.preview().replaceAll(
					"\\s*\\[dmo:\\d{1,20}\\.(?:png|gif)]", "");
			result.put(contact.uuid(), new SidebarContact(contact.uuid(), contact.name(),
					Component.literal(preview), contact.created(), contact.unread(),
					DirectMessages.FriendState.NONE, false));
		}
		for (DirectMessages.Friend friend : DirectMessages.friends()) {
			SidebarContact old = result.get(friend.uuid());
			// What somebody is listening to beats where they are standing: it is
			// the line you would actually want to read, and it is the one that
			// gives you something to do about it.
			JamDirectory.Jam jam = JamDirectory.listeningTo(friend.name());
			Component subtitle = jam != null
					? Component.translatable("wavechat.friends.listening_to", jam.title())
					: friend.online()
					? Component.translatable("wavechat.friends.online_at",
							presenceName(friend.serverName(), friend.serverAddress()))
					: Component.translatable("wavechat.friends.offline");
			result.put(friend.uuid(), mergeSocial(old, friend.uuid(), friend.name(), subtitle,
					DirectMessages.FriendState.FRIEND, friend.online()));
		}
		for (DirectMessages.FriendRequest request : DirectMessages.incomingRequests()) {
			SidebarContact old = result.get(request.uuid());
			result.put(request.uuid(), mergeSocial(old, request.uuid(), request.name(),
					Component.translatable("wavechat.friends.request_incoming"),
					DirectMessages.FriendState.INCOMING, false));
		}
		for (DirectMessages.FriendRequest request : DirectMessages.outgoingRequests()) {
			SidebarContact old = result.get(request.uuid());
			result.put(request.uuid(), mergeSocial(old, request.uuid(), request.name(),
					Component.translatable("wavechat.friends.request_outgoing"),
					DirectMessages.FriendState.OUTGOING, false));
		}
		if (targetUuid != null && !result.containsKey(targetUuid)) {
			result.put(targetUuid, new SidebarContact(targetUuid, targetName, Component.empty(),
					0, 0, DirectMessages.FriendState.NONE, false));
		}
		List<SidebarContact> contacts = new ArrayList<>(result.values());
		contacts.sort(Comparator.comparingInt(DirectMessagesScreen::contactPriority)
				.thenComparing(Comparator.comparingLong(SidebarContact::created).reversed())
				.thenComparing(SidebarContact::name, String.CASE_INSENSITIVE_ORDER));
		return contacts;
	}

	private static SidebarContact mergeSocial(SidebarContact old, String uuid, String name,
			Component subtitle, DirectMessages.FriendState state, boolean online) {
		return new SidebarContact(uuid, name, subtitle, old == null ? 0 : old.created(),
				old == null ? 0 : old.unread(), state, online);
	}

	private static int contactPriority(SidebarContact contact) {
		if (contact.state() == DirectMessages.FriendState.INCOMING) return 0;
		if (contact.state() == DirectMessages.FriendState.FRIEND && contact.online()) return 1;
		if (contact.state() == DirectMessages.FriendState.FRIEND) return 2;
		if (contact.state() == DirectMessages.FriendState.OUTGOING) return 3;
		return 4;
	}

	private static String presenceName(String serverName, String serverAddress) {
		String name = serverName == null || serverName.isBlank() ? "Minecraft" : serverName;
		return serverAddress == null || serverAddress.isBlank() || serverAddress.equals(name)
				? name : name + " · " + serverAddress;
	}

	private void runSocialAction() {
		if (targetUuid == null || !socialAction.compareAndSet(false, true)) {
			return;
		}
		var state = DirectMessages.friendState(targetUuid);
		java.util.concurrent.CompletableFuture<Boolean> future = switch (state) {
			case NONE -> DirectMessages.requestFriend(targetUuid, targetName);
			case INCOMING -> DirectMessages.acceptFriend(targetUuid, targetName);
			case FRIEND -> DirectMessages.removeFriend(targetUuid, targetName);
			case OUTGOING -> java.util.concurrent.CompletableFuture.completedFuture(false);
		};
		future.whenComplete((ok, error) -> this.minecraft.execute(() -> socialAction.set(false)));
	}

	private Component socialActionLabel() {
		if (socialAction.get()) return Component.translatable("wavechat.friends.updating");
		return switch (DirectMessages.friendState(targetUuid)) {
			case NONE -> Component.translatable("wavechat.friends.add");
			case INCOMING -> Component.translatable("wavechat.friends.accept");
			case OUTGOING -> Component.translatable("wavechat.friends.pending");
			case FRIEND -> Component.translatable("wavechat.friends.remove");
		};
	}

	private int socialActionWidth() {
		return Math.min(112, Math.max(54, this.font.width(socialActionLabel()) + 12));
	}

	private int socialActionX() {
		return this.width - 10 - socialActionWidth();
	}

	/** Where the music button sits: to the left of the friend one, always. */
	private int inviteX() {
		return socialActionX() - (inviteButton == null ? 74 : inviteButton.getWidth()) - 4;
	}

	@Override
	public boolean keyPressed(int key, int scan, int modifiers) {
		if (emotePicker != null) {
			if (key == 256) {
				emotePicker = null;
				return true;
			}
			if (key == 259 && emotePicker.backspace()) {
				return true;
			}
		}
		if (suggestions != null && suggestions.keyPressed(key, scan, modifiers)) {
			return true;
		}
		if ((key == 257 || key == 335) && input != null && input.isFocused()) {
			send();
			return true;
		}
		return super.keyPressed(key, scan, modifiers);
	}

	@Override
	public boolean charTyped(char character, int modifiers) {
		if (emotePicker != null && (Character.isLetterOrDigit(character)
				|| character == '_' || character == '-')) {
			emotePicker.type(character);
			return true;
		}
		return super.charTyped(character, modifiers);
	}

	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		if (button == 0 && emotePicker != null) {
			if (emoteButton != null && emoteButton.isMouseOver(mouseX, mouseY)) {
				return super.mouseClicked(mouseX, mouseY, button);
			}
			if (emotePicker.inside(mouseX, mouseY)) {
				String inserted = emotePicker.clicked(mouseX, mouseY);
				if (inserted != null) {
					input.insertText(inserted);
				}
				return true;
			}
			emotePicker = null;
		}
		if (suggestions != null && suggestions.mouseClicked(mouseX, mouseY, button)) {
			return true;
		}
		if (button == 0) {
			for (JamHit hit : jamHits) {
				if (hit.covers(mouseX, mouseY)) {
					JamInvite.join(hit.id(), hit.epoch(), message -> { });
					this.minecraft.getSoundManager().play(
							net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
									net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.0F));
					return true;
				}
			}
		}
		if (button == 0 && targetUuid != null && mouseX >= socialActionX()
				&& mouseX < socialActionX() + socialActionWidth()
				&& mouseY >= TOP + 5 && mouseY < TOP + 24
				&& DirectMessages.friendState(targetUuid) != DirectMessages.FriendState.OUTGOING) {
			runSocialAction();
			return true;
		}
		if (button == 0 && mouseX >= 4 && mouseX < CONTACT_W
				&& mouseY >= TOP && mouseY < this.height - BOTTOM) {
			int row = ((int) mouseY - TOP) / CONTACT_H + contactScroll;
			List<SidebarContact> contacts = visibleContacts();
			if (row >= 0 && row < contacts.size()) {
				SidebarContact contact = contacts.get(row);
				select(contact.uuid(), contact.name());
				return true;
			}
		}
		return super.mouseClicked(mouseX, mouseY, button);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (emotePicker != null && emotePicker.inside(mouseX, mouseY)) {
			emotePicker.scroll(scrollY);
			return true;
		}
		if (suggestions != null && suggestions.mouseScrolled(scrollY)) {
			return true;
		}
		if (mouseX < CONTACT_W) {
			int visible = Math.max(1, (this.height - TOP - BOTTOM) / CONTACT_H);
			int max = Math.max(0, visibleContacts().size() - visible);
			contactScroll = Math.max(0, Math.min(max,
					contactScroll - (int) Math.signum(scrollY)));
		} else if (targetUuid != null) {
			int max = Math.max(0, DirectMessages.conversation(targetUuid).size() - 1);
			// Here we ADD and in the list next to it we subtract, and that is not a
			// slip: the conversation is painted bottom-up from the newest message, so
			// scrolling up means going back in time, that is, a larger messageScroll.
			// With a subtraction, scrolling up went down.
			messageScroll = Math.max(0, Math.min(max,
					messageScroll + (int) Math.signum(scrollY)));
		}
		return true;
	}

	/**
	 * The panels go behind the widgets, not after them: since 1.21.6 everything is
	 * drawn in the order it is asked for, and the header hid the tabs' own labels.
	 */
	@Override
	public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) {
		super.renderBackground(g, mouseX, mouseY, delta);
		g.fill(0, 0, this.width, TOP - 2, 0xD0100018);
		g.fill(4, TOP, CONTACT_W, this.height - BOTTOM, 0xD0181520);
		g.fill(CONTACT_W + 4, TOP, this.width - 4, this.height - BOTTOM, 0xC0100E16);
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
		MediaStore.pumpUploads();
		// Kept fresh while this screen is open, and no fresher: the heartbeat
		// feeding it only speaks every fifteen seconds anyway.
		JamDirectory.refresh(10_000);
		if (inviteButton != null) {
			// Kept next to the friend button, which changes width with its label,
			// and kept honest about whether there is anything playing right now:
			// both can change while this screen is open.
			inviteButton.visible = targetUuid != null;
			inviteButton.setWidth(Math.min(130, Math.max(70,
					this.font.width(inviteButton.getMessage()) + 14)));
			inviteButton.setX(inviteX());
			updateInputState();
		}
		super.render(g, mouseX, mouseY, delta);
		// No title text any more: the tabs say where you are, and the words were
		// sitting exactly where the tabs now go.
		// Under the contacts, where nothing else is drawn. At the top right it sat
		// on the tabs as soon as it was longer than a word (21-dic, 854 wide).
		// Colours carry their alpha: from 1.21.6 a colour without it is not drawn.
		int statusY = this.height - BOTTOM + 3;
		for (var line : this.font.split(DirectMessages.status(), CONTACT_W - 8)) {
			if (statusY > this.height - 10) break;
			g.drawString(this.font, line, 8, statusY,
					DirectMessages.statusError() ? 0xFFFF7777 : 0xFF8ED081, false);
			statusY += 10;
		}

		renderContacts(g, mouseX, mouseY);
		renderConversation(g, mouseX, mouseY);
		if (targetUuid != null) {
			DirectMessages.markRead(targetUuid);
		}
		if (suggestions != null && emotePicker == null) {
			g.pose().pushPose();
			g.pose().translate(0.0F, 0.0F, 200.0F);
			suggestions.render(g, mouseX, mouseY);
			g.pose().popPose();
		}
		if (emotePicker != null) {
			emotePicker.render(g, this.font, mouseX, mouseY);
		}
	}

	private void renderContacts(GuiGraphics g, int mouseX, int mouseY) {
		List<SidebarContact> contacts = visibleContacts();
		int visible = Math.max(1, (this.height - TOP - BOTTOM) / CONTACT_H);
		if (contacts.isEmpty()) {
			g.drawWordWrap(this.font, Component.translatable("wavechat.dm.empty"),
					9, TOP + 8, CONTACT_W - 14, 0xFF999999);
			return;
		}
		for (int i = 0; i < visible && i + contactScroll < contacts.size(); i++) {
			SidebarContact contact = contacts.get(i + contactScroll);
			int y = TOP + i * CONTACT_H;
			boolean selected = contact.uuid().equals(targetUuid);
			boolean hover = mouseX >= 4 && mouseX < CONTACT_W
					&& mouseY >= y && mouseY < y + CONTACT_H;
			if (selected || hover) {
				g.fill(5, y + 1, CONTACT_W - 1, y + CONTACT_H - 1,
						selected ? 0x905A4A9C : 0x40FFFFFF);
			}
			PlayerFaces.draw(g, contact.uuid(), contact.name(), 9, y + 6, FACE);
			int textX = 9 + FACE + 5;
			int textW = CONTACT_W - textX - 5;
			String prefix = contact.state() == DirectMessages.FriendState.FRIEND
					? (contact.online() ? "● " : "○ ") : "";
			String name = prefix + contact.name()
					+ (contact.unread() > 0 ? " (" + contact.unread() + ")" : "");
			g.drawString(this.font, this.font.plainSubstrByWidth(name, textW),
					textX, y + 4, contact.unread() > 0 ? 0xFFFFD866
							: contact.online() ? 0xFF78E08A : 0xFFFFFFFF, false);
			FormattedCharSequence subtitle = this.font.split(xyz.w4ve.wavemotes.client.EmojiFont.apply(contact.subtitle()), textW)
					.stream().findFirst().orElse(FormattedCharSequence.EMPTY);
			boolean listening = JamDirectory.listeningTo(contact.name()) != null;
			g.drawString(this.font, subtitle, textX, y + 16,
					listening ? 0xFF9EE7F5 : contact.online() ? 0xFF78C98A : 0xFF888888, false);
		}
	}

	private void renderConversation(GuiGraphics g, int mouseX, int mouseY) {
		int left = CONTACT_W + 12;
		int right = this.width - 10;
		if (targetUuid == null) {
			g.drawCenteredString(this.font, Component.translatable("wavechat.dm.select"),
					(CONTACT_W + this.width) / 2, this.height / 2, 0xFF999999);
			return;
		}
		PlayerFaces.draw(g, targetUuid, targetName, left, TOP + 2, FACE);
		g.drawString(this.font, Component.literal(targetName), left + FACE + 5, TOP + 4,
				0xFFFFCCFF, false);
		DirectMessages.Friend friend = DirectMessages.friend(targetUuid);
		DirectMessages.FriendState friendState = DirectMessages.friendState(targetUuid);
		JamDirectory.Jam theirJam = JamDirectory.listeningTo(targetName);
		Component presence = theirJam != null
				? Component.translatable("wavechat.friends.listening_to", theirJam.title())
				: friend != null && friend.online()
				? Component.translatable("wavechat.friends.online_at",
						presenceName(friend.serverName(), friend.serverAddress()))
				: friendState == DirectMessages.FriendState.FRIEND
						? Component.translatable("wavechat.friends.offline")
						: friendState == DirectMessages.FriendState.INCOMING
								? Component.translatable("wavechat.friends.request_incoming")
								: friendState == DirectMessages.FriendState.OUTGOING
										? Component.translatable("wavechat.friends.request_outgoing")
										: Component.translatable("wavechat.friends.not_friend");
		g.drawString(this.font, this.font.plainSubstrByWidth(presence.getString(),
				Math.max(30, inviteX() - left - FACE - 11)), left + FACE + 5, TOP + 16,
				theirJam != null ? 0xFF9EE7F5
						: friend != null && friend.online() ? 0xFF78E08A : 0xFF888888, false);

		Component action = socialActionLabel();
		int actionX = socialActionX();
		int actionW = socialActionWidth();
		boolean actionEnabled = friendState != DirectMessages.FriendState.OUTGOING
				&& !socialAction.get();
		boolean actionHover = actionEnabled && mouseX >= actionX && mouseX < actionX + actionW
				&& mouseY >= TOP + 5 && mouseY < TOP + 24;
		int actionFill = !actionEnabled ? 0xFF28242E : actionHover ? 0xFF7563B8 : 0xFF4E416F;
		g.fill(actionX, TOP + 5, actionX + actionW, TOP + 24, 0xFF15111D);
		g.fill(actionX + 1, TOP + 6, actionX + actionW - 1, TOP + 23, actionFill);
		g.drawCenteredString(this.font,
				this.font.plainSubstrByWidth(action.getString(), actionW - 6),
				actionX + actionW / 2, TOP + 10, actionEnabled ? 0xFFFFFFFF : 0xFF777777);
		List<DirectMessages.Message> messages = DirectMessages.conversation(targetUuid);
        long newest=messages.isEmpty()?0:messages.getLast().id();
        if(messageScroll>0 && newestVisibleId>0 && newest>newestVisibleId)
            messageScroll+=messages.stream().filter(m->m.id()>newestVisibleId).count();
        messageScroll=Math.min(messageScroll,Math.max(0,messages.size()-1));
		int index = messages.size() - 1 - messageScroll;
		int y = this.height - BOTTOM - 7;
		String mine = DirectMessages.selfUuid();
		jamHits.clear();
		// The conversation is painted bottom-up, so every message looks at the
		// older one above it to decide two things: whether they are the same
		// burst (same player, same day, minutes apart) and so share a header,
		// and whether a day divider has to be drawn in between.
		boolean newerGrouped = false;
		while (index >= 0 && y > CONVERSATION_TOP) {
			DirectMessages.Message message = messages.get(index--);
			DirectMessages.Message older = index >= 0 ? messages.get(index) : null;
			boolean sameDay = older != null && sameDay(older.created(), message.created());
			boolean grouped = sameDay
					&& older.senderUuid().equals(message.senderUuid())
					&& message.created() - older.created() < GROUP_WINDOW_MS;
			boolean firstOfDay = older == null || !sameDay;
			// An invitation is not text to be read: the token comes out of the
			// line and goes back in as something you can press. Sent as plain
			// chat it already becomes a button; here the bubble is painted by
			// hand, so the button has to be painted by hand too.
			JamInvite.Session session = JamInvite.find(message.body());
			String text = session == null ? message.body() : JamInvite.strip(message.body());
			Component body = xyz.w4ve.wavemotes.client.EmojiFont.apply(ChatMedia.expandEmotes(Component.literal(text)));
			List<FormattedCharSequence> lines = this.font.split(body, Math.max(40, right - left - 8));
			int height = (grouped ? 5 : 12) + lines.size() * 12 + (session == null ? 0 : 14);
			int divider = firstOfDay ? DAY_DIVIDER_H : 0;
			y -= height;
			if (y - divider < CONVERSATION_TOP) {
				break;
			}
			boolean own = message.senderUuid().equals(mine);
			int bubble = own ? 0x80412F63 : 0x80303A42;
			// Grouped messages give up the 2px gap so the burst reads as one block.
			g.fill(left, y, right, y + height - (newerGrouped ? 0 : 2), bubble);
			if (!grouped) {
				String name = message.senderName();
				g.drawString(this.font, name, left + 4, y + 3, own ? 0xFFD5B8FF : 0xFF8ED8FF, false);
				// drawString does not hand back the caret in every version, so
				// the stamp is placed by measuring the name.
				g.drawString(this.font, stamp(message.created()),
						left + 8 + this.font.width(name), y + 3, 0xFF8A8A99, false);
			}
			int lineY = y + (grouped ? 3 : 13);
			for (FormattedCharSequence line : lines) {
				int drawn = AnimatedEmotes.draw(g, this.font, line,
						left + 4, lineY, 0xFFFFFFFF);
				if (drawn < 0) {
					g.drawString(this.font, line, left + 4, lineY, 0xFFFFFFFF, false);
				}
				lineY += 12;
			}
			if (session != null) {
				drawJamButton(g, left + 4, lineY, session, mouseX, mouseY);
			}
			newerGrouped = grouped;
			y -= grouped ? 0 : 3;
			if (firstOfDay) {
				y -= divider;
				drawDayDivider(g, left, right, y + 2, message.created());
			}
		}
	}

	/** The dated rule Discord puts between two days of a conversation. */
	private void drawDayDivider(GuiGraphics g, int left, int right, int y, long created) {
		Component label = dayLabel(created);
		int half = this.font.width(label) / 2;
		int mid = (left + right) / 2;
		int ruleY = y + 4;
		g.fill(left + 4, ruleY, Math.max(left + 4, mid - half - 6), ruleY + 1, 0x40FFFFFF);
		g.fill(Math.min(right - 4, mid + half + 6), ruleY, right - 4, ruleY + 1, 0x40FFFFFF);
		g.drawCenteredString(this.font, label, mid, y, 0xFF9A93A8);
	}

	/** "Today", "Yesterday" or the plain date, for the divider. */
	private static Component dayLabel(long created) {
		LocalDate date = dayOf(created);
		LocalDate today = LocalDate.now(ZoneId.systemDefault());
		if (date.equals(today)) {
			return Component.translatable("wavechat.dm.day.today");
		}
		if (date.equals(today.minusDays(1))) {
			return Component.translatable("wavechat.dm.day.yesterday");
		}
		return Component.literal(DAY.format(Instant.ofEpochMilli(created)));
	}

	/** The timestamp next to the name: "Today at 14:32". */
	private static Component stamp(long created) {
		LocalDate date = dayOf(created);
		LocalDate today = LocalDate.now(ZoneId.systemDefault());
		String clock = CLOCK.format(Instant.ofEpochMilli(created));
		if (date.equals(today)) {
			return Component.translatable("wavechat.dm.stamp.today", clock);
		}
		if (date.equals(today.minusDays(1))) {
			return Component.translatable("wavechat.dm.stamp.yesterday", clock);
		}
		return Component.translatable("wavechat.dm.stamp.date",
				DAY.format(Instant.ofEpochMilli(created)), clock);
	}

	private static boolean sameDay(long a, long b) {
		return dayOf(a).equals(dayOf(b));
	}

	private static LocalDate dayOf(long epochMillis) {
		return Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDate();
	}

	/** The "listen along" button inside a bubble, and where it landed. */
	private void drawJamButton(GuiGraphics g, int x, int y, JamInvite.Session session,
			int mouseX, int mouseY) {
		Component label = Component.translatable("wavechat.music.join_button");
		int width = this.font.width(label) + 10;
		int height = 13;
		boolean hover = mouseX >= x && mouseX < x + width && mouseY >= y - 1
				&& mouseY < y - 1 + height;
		g.fill(x, y - 1, x + width, y - 1 + height, hover ? 0xFF3E6E7A : 0xFF2A4A52);
		g.drawString(this.font, label, x + 5, y + 2, hover ? 0xFFFFFFFF : 0xFF9EE7F5, false);
		jamHits.add(new JamHit(x, y - 1, width, height, session.id(), session.epoch()));
	}

	@Override
	public void onClose() {
		this.minecraft.setScreen(parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	private static String normalizeUuid(String uuid) {
		String clean = uuid == null ? "" : uuid.replace("-", "").toLowerCase();
		return clean.matches("[0-9a-f]{32}") ? clean : null;
	}

	private static String cleanName(String name) {
		String clean = name == null ? "Player" : name.strip();
		return clean.matches("[A-Za-z0-9_]{1,16}") ? clean : "Player";
	}
}
