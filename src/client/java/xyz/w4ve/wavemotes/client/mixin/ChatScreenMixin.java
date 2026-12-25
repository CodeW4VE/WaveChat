package xyz.w4ve.wavemotes.client.mixin;

import net.minecraft.Util;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.CommandSuggestions;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import xyz.w4ve.wavemotes.client.WaveMotesConfig;
import xyz.w4ve.wavemotes.client.WaveChatScope;
import xyz.w4ve.wavemotes.client.media.ChatMedia;
import xyz.w4ve.wavemotes.client.media.ChatImageControls;
import xyz.w4ve.wavemotes.client.media.MediaStore;
import xyz.w4ve.wavemotes.client.media.MediaViewerScreen;
import xyz.w4ve.wavemotes.client.media.RecentMedia;
import xyz.w4ve.wavemotes.client.dm.DirectMessagesScreen;
import xyz.w4ve.wavemotes.client.dm.DirectMessages;
import xyz.w4ve.wavemotes.client.dm.UnreadBadge;
import xyz.w4ve.wavemotes.client.reply.ChatContextMenu;
import xyz.w4ve.wavemotes.client.reply.ChatRich;
import xyz.w4ve.wavemotes.client.reply.EmotePicker;
import xyz.w4ve.wavemotes.client.reply.RichTags;
import xyz.w4ve.wavemotes.client.reply.ChatReply;
import xyz.w4ve.wavemotes.client.reply.ChatEdit;
import xyz.w4ve.wavemotes.client.reply.ReplyBar;
import xyz.w4ve.wavemotes.client.reply.ReplyTarget;
import xyz.w4ve.wavemotes.client.upload.ImageSources;
import xyz.w4ve.wavemotes.client.upload.UploadService;

import java.util.List;

/** Click on a chat image: opens it fullscreen. */
@Mixin(ChatScreen.class)
public abstract class ChatScreenMixin extends Screen implements xyz.w4ve.wavemotes.client.chat.ChatDraftHost,
		xyz.w4ve.wavemotes.client.reply.PickerTyping {
	@Shadow @Final protected EditBox input;
	@Shadow CommandSuggestions commandSuggestions;

	/** The right click menu, while it is open. */
	private ChatContextMenu wavemotes$menu;

	/** The emote picker, while it is open. */
	private EmotePicker wavemotes$picker;
	private String wavemotes$reactionTarget;

    @org.spongepowered.asm.mixin.Unique public boolean wavechat$legacyPopupOpen() {
        return wavemotes$menu != null || wavemotes$picker != null;
    }

	/** Original body when the box is editing, not writing a new one. */
	private String wavemotes$editingOriginal;

	/** The pending reply, drawn above the input bar. */
	private ReplyBar wavemotes$reply;

	/** Dragging of the vanilla history bar. */
	private boolean wavemotes$draggingChatScroll;
	private double wavemotes$scrollGrab;
	/** Timeline entry or vanilla message being answered, to walk from it with the arrows. */
	@org.spongepowered.asm.mixin.Unique private Object wavemotes$replyKey;

	/** Measurements of the buttons stuck to the right end of the bar. */
	private static final int WM_BTN = 14;
	private static final int WM_DM_W = 18;

	private int wavemotes$btnX() {
		return this.width - WM_BTN - 3;
	}

	private int wavemotes$btnY() {
		return this.height - 14;
	}

	private int wavemotes$dmBtnX() {
		return this.width - WM_DM_W - 3 - (wavemotes$pickerUsable() ? WM_BTN + 4 : 0);
	}

	/**
	 * Outside the listed servers the chat bar stays vanilla: no buttons, no
	 * narrowing and no shortcuts.
	 */
	private boolean wavemotes$barUsable() {
		return WaveChatScope.active();
	}

	/** The picker serves emotes and GIFs: one of the two being on is enough. */
	private boolean wavemotes$pickerUsable() {
		WaveMotesConfig cfg = WaveMotesConfig.get();
		return wavemotes$barUsable() && (cfg.builtinEmotesEnabled || cfg.chatMediaEnabled);
	}

	/**
	 * Makes room for the button by narrowing the input bar.
	 *
	 * <p>The button is drawn over the right end, so without this a long message
	 * slid underneath and you could not read the end of it. It goes in
	 * {@code init}, which is also what runs when the window is resized.
	 */
	@Inject(method = "init", at = @At("TAIL"))
	private void wavemotes$shrinkInput(CallbackInfo ci) {
		if (!wavemotes$barUsable()) {
			return;
		}
		int reserved = WM_DM_W + 4 + (wavemotes$pickerUsable() ? WM_BTN + 4 : 0);
		this.input.setWidth(this.input.getWidth() - reserved);
	}

	/**
	 * Fills in {@code <item>}, {@code <entity>} and {@code <player:Nick>} right
	 * before sending. Here and not at draw time: the message has to go out as
	 * plain text, or everyone would see their own hand instead of the hand of
	 * whoever spoke.
	 */
	@Inject(method = "normalizeChatMessage", at = @At("RETURN"), cancellable = true)
	private void wavemotes$richTags(String message, CallbackInfoReturnable<String> cir) {
		String out = cir.getReturnValue();
		if (!wavemotes$barUsable()) {
			return; // fuera de la lista el mensaje sale tal cual se escribio
		}
		if (WaveMotesConfig.get().richTagsEnabled) {
			out = RichTags.expand(out);
		}
		// Same rule as the box, once more on send, so every way out agrees. A
		// command only gets it inside its free text (/msg, /tell, /w, /me...).
		out = xyz.w4ve.wavemotes.client.EmoteCatalog.expandOutgoing(out);
		// The quote is attached here, on send, and not in the text box. Commands go
		// out untouched: a quote in front of "/tp" would be a broken command.
		if (wavemotes$reply != null && !wavemotes$reply.isPrivate() && !out.isEmpty() && !out.startsWith("/")) {
			out = ChatReply.compose(wavemotes$reply.author(), wavemotes$reply.quoted(), out);
			wavemotes$cancelReply();
		}
		cir.setReturnValue(out);
	}

	@Inject(method = "removed", at = @At("TAIL"))
	private void wavemotes$saveRecent(CallbackInfo ci) {
		// When chat closes and not on every image seen: writing the JSON for each
		// token that goes by would mean touching disk in the middle of the render.
		RecentMedia.saveIfDirty();
		// The reply belongs to this screen; its highlight must not outlive it.
		xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.highlight(null);
	}

	private boolean wavemotes$onButton(double mouseX, double mouseY) {
		int bx = wavemotes$btnX();
		int by = wavemotes$btnY();
		return mouseX >= bx && mouseX < bx + WM_BTN && mouseY >= by && mouseY < by + WM_BTN;
	}

	private boolean wavemotes$onDmButton(double mouseX, double mouseY) {
		int bx = wavemotes$dmBtnX();
		int by = wavemotes$btnY();
		return mouseX >= bx && mouseX < bx + WM_DM_W && mouseY >= by && mouseY < by + WM_BTN;
	}

	protected ChatScreenMixin() {
		super(null);
	}

	private record WaveScrollbar(double x0, double x1, double top, double bottom,
			double thumbTop, double thumbBottom, int maxScroll) {}

	private WaveScrollbar wavemotes$scrollbar() {
		ChatComponentAccessor access = (ChatComponentAccessor) this.minecraft.gui.getChat();
		int total = access.wavemotes$trimmedMessages().size();
		int visible = Math.min(total, this.minecraft.gui.getChat().getLinesPerPage());
		if (visible <= 0 || total <= visible) {
			return null;
		}
		double scale = this.minecraft.gui.getChat().getScale();
		double bottom = this.height - 40.0;
		double trackHeight = visible * access.wavemotes$getLineHeight() * scale;
		double top = bottom - trackHeight;
		double thumbHeight = Math.max(4.0, trackHeight * visible / total);
		int maxScroll = total - visible;
		double travel = trackHeight - thumbHeight;
		double thumbBottom = bottom - travel * access.wavemotes$scrollbarPos() / maxScroll;
		double thumbTop = thumbBottom - thumbHeight;
		double localWidth = Math.ceil(this.minecraft.gui.getChat().getWidth() / scale);
		double x0 = (localWidth + 7.0) * scale;
		return new WaveScrollbar(x0 - 2.0, x0 + Math.max(4.0, 3.0 * scale),
				top, bottom, thumbTop, thumbBottom, maxScroll);
	}

 @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
 private void wavemotes$reaction(double x,double y,int button,CallbackInfoReturnable<Boolean> cir){
  if(button==0&&wavemotes$menu==null&&wavemotes$picker==null&&xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.clickReaction(x,y))cir.setReturnValue(true);
 }
	@Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
	private void wavemotes$clickChatScrollbar(double mouseX, double mouseY, int button,
			CallbackInfoReturnable<Boolean> cir) {
		WaveScrollbar bar = wavemotes$scrollbar();
		if (button != 0 || bar == null || mouseX < bar.x0() || mouseX > bar.x1()
				|| mouseY < bar.top() || mouseY > bar.bottom()) {
			return;
		}
		wavemotes$draggingChatScroll = true;
		wavemotes$scrollGrab = mouseY >= bar.thumbTop() && mouseY <= bar.thumbBottom()
				? mouseY - bar.thumbTop() : (bar.thumbBottom() - bar.thumbTop()) / 2.0;
		wavemotes$moveChatScrollbar(mouseY, bar);
		cir.setReturnValue(true);
	}

	@Override
	public boolean mouseDragged(double mouseX, double mouseY, int button,
			double dragX, double dragY) {
		if (!wavemotes$draggingChatScroll || button != 0) {
			return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
		}
		WaveScrollbar bar = wavemotes$scrollbar();
		if (bar != null) {
			wavemotes$moveChatScrollbar(mouseY, bar);
		}
		return true;
	}

	@Override
	public boolean mouseReleased(double mouseX, double mouseY, int button) {
		if (button == 0) {
			wavemotes$draggingChatScroll = false;
		}
		return super.mouseReleased(mouseX, mouseY, button);
	}

	private void wavemotes$moveChatScrollbar(double mouseY, WaveScrollbar bar) {
		double thumbHeight = bar.thumbBottom() - bar.thumbTop();
		double travel = Math.max(1.0, (bar.bottom() - bar.top()) - thumbHeight);
		double wantedTop = Math.max(bar.top(), Math.min(bar.bottom() - thumbHeight,
				mouseY - wavemotes$scrollGrab));
		double ratio = (bar.bottom() - thumbHeight - wantedTop) / travel;
		int position = (int) Math.round(ratio * bar.maxScroll());
		ChatComponentAccessor access = (ChatComponentAccessor) this.minecraft.gui.getChat();
		access.wavemotes$setScrollbarPos(position);
		if (position == 0) {
			access.wavemotes$setNewMessageSinceScroll(false);
		}
	}

	/**
	 * The emote button and the picker are handled before anything else: otherwise
	 * the click lands in the chat underneath and closes the picker on top of that.
	 */
	@Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
	private void wavemotes$pickerClick(double mouseX, double mouseY, int button,
			CallbackInfoReturnable<Boolean> cir) {
		if (button != 0) {
			return;
		}
		if (wavemotes$onDmButton(mouseX, mouseY)) {
			wavemotes$picker = null;
			this.minecraft.setScreen(new DirectMessagesScreen((Screen) (Object) this));
			cir.setReturnValue(true);
			return;
		}
		if (wavemotes$picker != null) {
			if (wavemotes$picker.inside(mouseX, mouseY)) {
				String insert = wavemotes$picker.clicked(mouseX, mouseY);
				if (insert != null) {
					if (wavemotes$reactionTarget == null) {
						this.input.insertText(insert);
					} else {
						xyz.w4ve.wavemotes.client.chat.ChatSync.react(wavemotes$reactionTarget, insert.strip());
						wavemotes$picker = null;
						wavemotes$reactionTarget = null;
					}
				}
				cir.setReturnValue(true);
				return;
			}
			// A click outside closes it, like any dropdown.
			wavemotes$picker = null;
			cir.setReturnValue(true);
			return;
		}
		if (wavemotes$pickerUsable() && wavemotes$onButton(mouseX, mouseY)) {
			wavemotes$reactionTarget = null;
			wavemotes$picker = new EmotePicker(
					this.width - EmotePicker.WIDTH - 2, this.height - 16 - EmotePicker.HEIGHT);
			cir.setReturnValue(true);
		}
	}

	/**
	 * Right click on a line: a menu with reply, copy and (if the line is an image)
	 * open it. This is the path Hugo asked for a while back, so you can answer
	 * somebody without losing track of what was being talked about.
	 */
	@Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
	private void wavemotes$contextMenu(double mouseX, double mouseY, int button,
			CallbackInfoReturnable<Boolean> cir) {
		if (!wavemotes$barUsable() && wavemotes$menu == null) {
			return;
		}
		// With the menu open, any click is handled by the menu first.
		if (wavemotes$menu != null) {
			boolean inside = wavemotes$menu.click(mouseX, mouseY);
			wavemotes$menu = null;
			if (inside) {
				cir.setReturnValue(true);
			}
			return;
		}
		if (button != 1) {
			return;
		}
		ReplyTarget target = wavemotes$targetAt(mouseX, mouseY);
		if (target != null && target.isPrivate()) {
			// A whisper gets its own short menu: answering in private, the
			// conversation, and copy. Nothing that would put it in public chat
			// (quote, reactions, edit).
			if (Screen.hasShiftDown()) {
				wavemotes$startReply(target);
				cir.setReturnValue(true);
				return;
			}
			DirectMessages.Partner partner = target.privateTo();
			String whisper = wavemotes$messageAt(mouseX, mouseY);
			java.util.List<ChatContextMenu.Item> items = new java.util.ArrayList<>();
			items.add(new ChatContextMenu.Item(
					Component.translatable("wavechat.menu.reply_private", partner.name()),
					() -> wavemotes$startReply(target)));
			items.add(new ChatContextMenu.Item(
					Component.translatable("wavechat.menu.dm", partner.name()),
					() -> this.minecraft.setScreen(new DirectMessagesScreen(
							(Screen) (Object) this, partner.uuid(), partner.name()))));
			if (whisper != null) {
				items.add(new ChatContextMenu.Item(
						Component.translatable("wavechat.menu.copy"),
						() -> this.minecraft.keyboardHandler.setClipboard(whisper)));
			}
			wavemotes$menu = new ChatContextMenu((int) mouseX, (int) mouseY, this.font, items);
			cir.setReturnValue(true);
			return;
		}
		String line = wavemotes$messageAt(mouseX, mouseY);
		if (line == null) {
			return;
		}
		java.util.List<ChatContextMenu.Item> items = new java.util.ArrayList<>();
		String author = ChatReply.authorOf(line);
		if (Screen.hasShiftDown() && target != null) {
			wavemotes$startReply(target);
			cir.setReturnValue(true);
			return;
		}
		if (target != null) {
			items.add(new ChatContextMenu.Item(
					Component.translatable("wavechat.menu.reply", target.author()),
					() -> wavemotes$startReply(target)));
		}
		if (xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.active()) {
			var entry = xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.entryAt(mouseX, mouseY);
			if (entry != null && !entry.privateMessage() && !entry.id.isEmpty()) {
				items.add(new ChatContextMenu.Item(Component.translatable("wavechat.menu.react"), () -> {
					wavemotes$reactionTarget = entry.id;
					wavemotes$picker = new EmotePicker(this.width - EmotePicker.WIDTH - 2,
							this.height - 16 - EmotePicker.HEIGHT, false, true);
				}));
			}
		}
		String self = this.minecraft.getUser().getName();
		if (author != null && !author.equalsIgnoreCase(self) && this.minecraft.getConnection() != null) {
			String lookup = author.replaceFirst("\\s+\\[[^]]+]$", "");
			var player = this.minecraft.getConnection().getPlayerInfo(lookup);
			if (player != null) {
				String playerUuid = player.getProfile().getId().toString();
				String playerName = player.getProfile().getName();
				items.add(new ChatContextMenu.Item(
						Component.translatable("wavechat.menu.dm", playerName),
						() -> this.minecraft.setScreen(new DirectMessagesScreen(
								(Screen) (Object) this, playerUuid, playerName))));
				DirectMessages.FriendState state = DirectMessages.friendState(playerUuid);
				if (state == DirectMessages.FriendState.NONE) {
					items.add(new ChatContextMenu.Item(
							Component.translatable("wavechat.menu.friend_add", playerName),
							() -> wavemotes$friendAction(false, playerUuid, playerName)));
				} else if (state == DirectMessages.FriendState.INCOMING) {
					items.add(new ChatContextMenu.Item(
							Component.translatable("wavechat.menu.friend_accept", playerName),
							() -> wavemotes$friendAction(true, playerUuid, playerName)));
				}
			}
		}
		if (author != null && author.equalsIgnoreCase(self)) {
			String body = ChatReply.wireBodyOf(line);
			items.add(new ChatContextMenu.Item(
					Component.translatable("wavechat.menu.edit"),
					() -> wavemotes$startEdit(body, ChatReply.replyTargetBody(body))));
		}
		items.add(new ChatContextMenu.Item(
				Component.translatable("wavechat.menu.copy"),
				() -> this.minecraft.keyboardHandler.setClipboard(line)));
		ChatMedia.Marker marker = wavemotes$markerAt(mouseX, mouseY);
		Style clickedStyle = this.minecraft.gui.getChat().getClickedComponentStyleAt(mouseX, mouseY);
		ChatMedia.ExternalEmote external = ChatMedia.externalEmoteOf(clickedStyle);
		if (external != null) {
			items.add(new ChatContextMenu.Item(
					Component.translatable("wavechat.menu.save_emote", external.name()),
					() -> wavemotes$saveExternalEmote(external)));
		}
		if (marker != null) {
			items.add(new ChatContextMenu.Item(
					Component.translatable("wavechat.menu.image_smaller"),
					() -> wavemotes$resizeImage(mouseX, mouseY, 0.75)));
			items.add(new ChatContextMenu.Item(
					Component.translatable("wavechat.menu.image_larger"),
					() -> wavemotes$resizeImage(mouseX, mouseY, 1.25)));
			items.add(new ChatContextMenu.Item(
					Component.translatable("wavechat.menu.image_hide"),
					() -> wavemotes$hideImage(mouseX, mouseY)));
			items.add(new ChatContextMenu.Item(
					Component.translatable("wavechat.menu.open_image"),
					() -> this.minecraft.setScreen(
							new MediaViewerScreen(marker.id(), (Screen) (Object) this))));
			if (ChatMedia.videoSource(marker.id()) != null) {
				items.add(new ChatContextMenu.Item(
						Component.translatable("wavechat.menu.open_video"),
						() -> wavemotes$openVideo(marker.id())));
			}
		}
		wavemotes$menu = new ChatContextMenu((int) mouseX, (int) mouseY, this.font, items);
		cir.setReturnValue(true);
	}

	private void wavemotes$resizeImage(double mouseX, double mouseY, double factor) {
		ChatComponentAccessor chat = (ChatComponentAccessor) this.minecraft.gui.getChat();
		int index = chat.wavemotes$getMessageLineIndexAt(
				chat.wavemotes$screenToChatX(mouseX), chat.wavemotes$screenToChatY(mouseY));
		ChatImageControls.resize(chat.wavemotes$trimmedMessages(), index, factor,
				chat.wavemotes$getLineHeight());
	}

	private void wavemotes$hideImage(double mouseX, double mouseY) {
		ChatComponentAccessor chat = (ChatComponentAccessor) this.minecraft.gui.getChat();
		int index = chat.wavemotes$getMessageLineIndexAt(
				chat.wavemotes$screenToChatX(mouseX), chat.wavemotes$screenToChatY(mouseY));
		ChatImageControls.hide(chat.wavemotes$trimmedMessages(), index,
				chat.wavemotes$getLineHeight());
	}

	private void wavemotes$friendAction(boolean accept, String uuid, String name) {
		var future = accept ? DirectMessages.acceptFriend(uuid, name)
				: DirectMessages.requestFriend(uuid, name);
		future.thenAccept(ok -> this.minecraft.execute(() -> this.minecraft.gui.getChat().addMessage(
				Component.translatable(ok
						? accept ? "wavechat.friends.accepted" : "wavechat.friends.request_sent"
						: "wavechat.friends.action_failed", name))));
	}

	private void wavemotes$saveExternalEmote(ChatMedia.ExternalEmote emote) {
		String name = emote.name().matches("[A-Za-z0-9_]{1,64}") ? emote.name() : "emote";
		WaveMotesConfig cfg = WaveMotesConfig.get();
		cfg.savedExternalEmotes.put(name, emote.id() + (emote.animated() ? ".gif" : ".png"));
		cfg.save();
		this.minecraft.gui.getChat().addMessage(
				Component.translatable("wavechat.emote.saved", name));
	}

	private void wavemotes$startEdit(String original, String editable) {
		wavemotes$editingOriginal = original;
		this.input.setValue(editable);
		this.input.moveCursorToEnd(false);
		this.setInitialFocus(this.input);
	}

	/**
	 * In edit mode Enter calls the authenticated backend, it does not create
	 * another message.
	 */
	@Inject(method = "handleChatInput", at = @At("HEAD"), cancellable = true)
	private void wavemotes$submitEdit(String typed, boolean addToRecentChat, CallbackInfo ci) {
		// Replies and edits leave here, before normalizeChatMessage: a :joy:
		// the box did not turn into its emoji (pasted, picked from the list,
		// typed in a way that skipped the live expansion) still has to.
		String message = xyz.w4ve.wavemotes.client.EmoteCatalog.expandOutgoing(typed);
		if (wavemotes$editingOriginal == null && wavemotes$reply != null && wavemotes$reply.isPrivate()
				&& !message.strip().startsWith("/") && !message.isBlank()) {
			wavemotes$sendPrivateReply(message.strip(), addToRecentChat);
			ci.cancel();
			return;
		}
		if (wavemotes$editingOriginal == null && wavemotes$reply != null
				&& !wavemotes$reply.targetId().isEmpty() && !message.strip().startsWith("/") && !message.isBlank()) {
			String target = wavemotes$reply.targetId();
			var draft = wavemotes$reply;
			if (addToRecentChat) this.minecraft.gui.getChat().addRecentChat(message);
			wavemotes$cancelReply();
			var early = xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.active()
					? xyz.w4ve.wavemotes.client.chat.ChatTimeline.LIVE.pendingReply(this.minecraft.gui.getGuiTicks(),
							this.minecraft.getUser().getName(),
							this.minecraft.player == null ? null : this.minecraft.player.getDisplayName(),
							draft.author(), draft.quoted(), message,
							xyz.w4ve.wavemotes.client.chat.EarlyLook::of)
					: null;
			xyz.w4ve.wavemotes.client.chat.ChatSync.reply(target, message, draft.nonce(message)).thenAccept(ok -> this.minecraft.execute(() -> {
				if (!ok) xyz.w4ve.wavemotes.client.chat.ChatTimeline.LIVE.dropPending(early);
				if (!ok && this.minecraft.screen == null) {
					var restored = new net.minecraft.client.gui.screens.ChatScreen(message);
					this.minecraft.setScreen(restored);
					((xyz.w4ve.wavemotes.client.chat.ChatDraftHost) restored).wavechat$restoreReply(draft);
				}
				if (!ok) this.minecraft.gui.getChat().addMessage(Component.translatable("wavechat.chat.reply_failed")
						.withStyle(net.minecraft.ChatFormatting.GRAY));
			}));
			ci.cancel();
			return;
		}
		if (wavemotes$editingOriginal == null) {
			return;
		}
		String original = wavemotes$editingOriginal;
		wavemotes$editingOriginal = null;
		UploadService.editDiscordMessage(original, message);
		ci.cancel();
	}

	/**
	 * Marks who is being replied to. The input box keeps whatever the player had
	 * typed: the quote is drawn above and attached on send.
	 */
	private void wavemotes$startReply(ReplyTarget target) {
		String current = this.input.getValue();
		// Backwards compatibility: if a prefix was left inside the box (from an old
		// version or from a paste), it is pulled out and moved to the bar.
		int sep = current.indexOf(ChatReply.SEP);
		if (current.startsWith(ChatReply.ARROW) && sep >= 0) {
			this.input.setValue(current.substring(sep + ChatReply.SEP.length()));
		}
		wavemotes$reply = new ReplyBar(target.author(), ChatReply.replyTargetBody(target.quoted()));
		wavemotes$reply.targetId(target.messageId());
		wavemotes$reply.privateTo(target.privateTo());
		wavemotes$replyKey = target.key();
		xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.highlight(target.key());
		// The box trims itself so prefix plus message fit into the 256 of chat:
		// better that the letter does not go in than that it gets cut off on send.
		// A threaded or private reply carries no prefix, so it gets the whole box.
		this.input.setMaxLength(target.isPrivate() || !target.messageId().isEmpty() ? ChatReply.MAX_MESSAGE
				: ChatReply.budgetFor(target.author(), target.quoted()));
		this.input.moveCursorToEnd(false);
		this.setInitialFocus(this.input);
	}

	/** What the right click landed on, as something that can be answered. */
	private ReplyTarget wavemotes$targetAt(double mouseX, double mouseY) {
		if (xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.active()) {
			return ReplyTarget.of(xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.entryAt(mouseX, mouseY));
		}
		GuiMessage message = wavemotes$guiMessageAt(mouseX, mouseY);
		if (message != null) {
			return ReplyTarget.of(message);
		}
		String line = wavemotes$lineAt(mouseX, mouseY);
		String author = line == null ? null : ChatReply.authorOf(line);
		return author == null ? null : new ReplyTarget(author, ChatReply.bodyOf(line), "", null, null);
	}

	/**
	 * Shift + Up picks the newest message to answer and walks back one more on
	 * every press; Shift + Down walks forward, and past the newest it lets go.
	 * Plain Up/Down stay the sent history, and with a suggestion list open the
	 * arrows are the list's.
	 */
	@Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
	private void wavemotes$pickReplyWithArrows(int key, int scan, int modifiers,
			CallbackInfoReturnable<Boolean> cir) {
		if ((key != 265 && key != 264) || (modifiers & 1) == 0 || !wavemotes$barUsable()
				|| wavemotes$menu != null || wavemotes$picker != null || wavemotes$editingOriginal != null
				|| (this.commandSuggestions != null && this.commandSuggestions.isVisible())) {
			return;
		}
		List<ReplyTarget> targets = ReplyTarget.newestFirst();
		int current = -1;
		if (wavemotes$reply != null && wavemotes$replyKey != null) {
			for (int i = 0; i < targets.size(); i++) {
				if (targets.get(i).key() == wavemotes$replyKey) {
					current = i;
					break;
				}
			}
		}
		int next = ReplyTarget.step(current, targets.size(), key == 265);
		cir.setReturnValue(true);
		if (next == current) {
			return; // already at the oldest, or nothing to answer at all
		}
		if (next < 0) {
			wavemotes$cancelReply();
			return;
		}
		ReplyTarget target = targets.get(next);
		wavemotes$startReply(target);
		wavemotes$reveal(target.key());
	}

	/** Brings the picked message into view, in whichever renderer is on. */
	private void wavemotes$reveal(Object key) {
		if (xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.active()) {
			xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.reveal(key);
			return;
		}
		if (!(key instanceof GuiMessage message)) {
			return;
		}
		var chat = this.minecraft.gui.getChat();
		ChatComponentAccessor access = (ChatComponentAccessor) chat;
		List<GuiMessage.Line> lines = access.wavemotes$trimmedMessages();
		int bottom = -1, top = -1;
		for (int i = 0; i < lines.size(); i++) {
			if (lines.get(i).addedTime() == message.addedTime()) {
				if (bottom < 0) bottom = i;
				top = i;
			}
		}
		if (bottom >= 0) {
			access.wavemotes$setScrollbarPos(xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.scrollToShow(
					access.wavemotes$scrollbarPos(), chat.getLinesPerPage(), bottom, top, lines.size()));
		}
	}

	/**
	 * A private reply leaves as a DM to the other side. Never through chat: a
	 * failure puts the text back in the box instead of letting it fall into
	 * public chat.
	 */
	private void wavemotes$sendPrivateReply(String message, boolean addToRecentChat) {
		DirectMessages.Partner partner = wavemotes$reply.privateTo();
		ReplyBar draft = wavemotes$reply;
		if (addToRecentChat) this.minecraft.gui.getChat().addRecentChat(message);
		wavemotes$cancelReply();
		DirectMessages.send(partner.uuid(), partner.name(), message).thenAccept(ok -> this.minecraft.execute(() -> {
			if (ok) {
				return;
			}
			this.minecraft.gui.getChat().addMessage(DirectMessages.status().copy()
					.withStyle(net.minecraft.ChatFormatting.RED));
			if (this.minecraft.screen == null) {
				var restored = new net.minecraft.client.gui.screens.ChatScreen(message);
				this.minecraft.setScreen(restored);
				((xyz.w4ve.wavemotes.client.chat.ChatDraftHost) restored).wavechat$restoreReply(draft);
			}
		}));
	}

	@Override public void wavechat$restoreReply(ReplyBar reply) {
		wavemotes$reply = reply;
		this.input.setMaxLength(reply.isPrivate() || !reply.targetId().isEmpty() ? ChatReply.MAX_MESSAGE
				: ChatReply.budgetFor(reply.author(), reply.quoted()));
	}

	private void wavemotes$cancelReply() {
		wavemotes$reply = null;
		wavemotes$replyKey = null;
		xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.highlight(null);
		this.input.setMaxLength(ChatReply.MAX_MESSAGE);
	}

	@Inject(method = "render", at = @At("TAIL"))
	private void wavemotes$renderMenu(GuiGraphics g, int mouseX, int mouseY, float delta,
			CallbackInfo ci) {
		if (!wavemotes$barUsable()) {
			return;
		}
		int dmX = wavemotes$dmBtnX();
		int by = wavemotes$btnY();
		boolean dmHover = wavemotes$onDmButton(mouseX, mouseY);
		int unread = DirectMessages.unreadCount();
		int dmFill = dmHover ? 0xFF555555 : 0xC0222222;
		g.fill(dmX, by, dmX + WM_DM_W, by + WM_BTN, dmFill);
		g.fill(dmX, by, dmX + WM_DM_W, by + 1, 0xFF777777);
		g.fill(dmX, by + WM_BTN - 1, dmX + WM_DM_W, by + WM_BTN, 0xFF111111);
		g.fill(dmX, by, dmX + 1, by + WM_BTN, 0xFF777777);
		g.fill(dmX + WM_DM_W - 1, by, dmX + WM_DM_W, by + WM_BTN, 0xFF111111);
		String dmLabel = "DM";
		g.drawString(this.font, dmLabel, dmX + (WM_DM_W - this.font.width(dmLabel)) / 2, by + 3,
				unread > 0 ? 0xFFFFFFFF : 0xFFCCCCCC, false);
		UnreadBadge.draw(g, this.font, dmX + WM_DM_W, by, unread);
		if (wavemotes$pickerUsable()) {
			int bx = wavemotes$btnX();
			boolean hover = wavemotes$onButton(mouseX, mouseY) || wavemotes$picker != null;
			// With its own background and border: grey over the chat bar was invisible.
			int fill = hover ? 0xFF555555 : 0xC0222222;
			g.fill(bx, by, bx + WM_BTN, by + WM_BTN, fill);
			g.fill(bx, by, bx + WM_BTN, by + 1, 0xFF777777);
			g.fill(bx, by + WM_BTN - 1, bx + WM_BTN, by + WM_BTN, 0xFF111111);
			g.fill(bx, by, bx + 1, by + WM_BTN, 0xFF777777);
			g.fill(bx + WM_BTN - 1, by, bx + WM_BTN, by + WM_BTN, 0xFF111111);
			xyz.w4ve.wavemotes.client.WaveLogo.draw(g, bx + 1, by + 1);
		}
		if (wavemotes$reply != null) {
			wavemotes$reply.render(g, this.font, this.width, this.height, mouseX, mouseY);
		}
		if (wavemotes$picker != null) {
			wavemotes$picker.render(g, this.font, mouseX, mouseY);
		}
		if (wavemotes$menu != null) {
			wavemotes$menu.render(g, this.font, mouseX, mouseY);
		}
	}

	/** Plain text of the chat line under the cursor, or null. */
	private String wavemotes$lineAt(double mouseX, double mouseY) {
		Minecraft mc = Minecraft.getInstance();
		ChatComponentAccessor chat = (ChatComponentAccessor) mc.gui.getChat();
		int index = chat.wavemotes$getMessageLineIndexAt(
				chat.wavemotes$screenToChatX(mouseX), chat.wavemotes$screenToChatY(mouseY));
		List<GuiMessage.Line> lines = chat.wavemotes$trimmedMessages();
		if (index < 0 || index >= lines.size()) {
			return null;
		}
		StringBuilder sb = new StringBuilder();
		lines.get(index).content().accept((i, style, cp) -> {
			sb.appendCodePoint(cp);
			return true;
		});
		String text = sb.toString().trim();
		return text.isEmpty() ? null : text;
	}

	/**
	 * The full message the visual line belongs to. Vanilla stores the same
	 * {@code addedTime} on every wrapped piece; that way replying on the quote or
	 * on the reply gets the whole thing back, not just half a sentence.
	 */
	private String wavemotes$messageAt(double mouseX, double mouseY) {
		if (xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.active())
			return xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.messageAt(mouseX, mouseY);
		GuiMessage message = wavemotes$guiMessageAt(mouseX, mouseY);
		return message != null ? message.content().getString().trim() : wavemotes$lineAt(mouseX, mouseY);
	}

	/** The vanilla message under the mouse, or null if there is none with text. */
	private GuiMessage wavemotes$guiMessageAt(double mouseX, double mouseY) {
		Minecraft mc = Minecraft.getInstance();
		ChatComponentAccessor chat = (ChatComponentAccessor) mc.gui.getChat();
		int index = chat.wavemotes$getMessageLineIndexAt(
				chat.wavemotes$screenToChatX(mouseX), chat.wavemotes$screenToChatY(mouseY));
		List<GuiMessage.Line> lines = chat.wavemotes$trimmedMessages();
		if (index < 0 || index >= lines.size()) {
			return null;
		}
		int addedTime = lines.get(index).addedTime();
		for (GuiMessage message : chat.wavemotes$allMessages()) {
			if (message.addedTime() == addedTime && !message.content().getString().trim().isEmpty()) {
				return message;
			}
		}
		return null;
	}

	private ChatMedia.Marker wavemotes$markerAt(double mouseX, double mouseY) {
		Minecraft mc = Minecraft.getInstance();
		ChatComponentAccessor chat = (ChatComponentAccessor) mc.gui.getChat();
		int index = chat.wavemotes$getMessageLineIndexAt(
				chat.wavemotes$screenToChatX(mouseX), chat.wavemotes$screenToChatY(mouseY));
		List<GuiMessage.Line> lines = chat.wavemotes$trimmedMessages();
		if (index < 0 || index >= lines.size()) {
			return null;
		}
		return ChatMedia.markerOf(lines.get(index).content());
	}

	/**
	 * With the picker open the keyboard is its own: typing filters and Escape
	 * closes it without closing chat (which is what Escape normally does).
	 */
	@Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
	private void wavemotes$pickerKey(int key, int scan, int modifiers,
			CallbackInfoReturnable<Boolean> cir) {
		if (wavemotes$picker == null) {
			return;
		}
		if (key == 256) {
			wavemotes$picker = null;
			cir.setReturnValue(true);
			return;
		}
		if (key == 259 && wavemotes$picker.backspace()) {
			cir.setReturnValue(true);
			return;
		}
		// The letters themselves arrive through charTyped (see PickerTyping), with
		// the keyboard layout applied. Here the printable keys are only swallowed so
		// nothing else in the screen reacts to them while the picker is open.
		if ((key >= 65 && key <= 90) || (key >= 48 && key <= 57) || key == 45 || key == 32) {
			cir.setReturnValue(true);
		}
	}

	@Override
	public boolean wavechat$pickerChar(char character) {
		if (wavemotes$picker == null) {
			return false;
		}
		// Letters, digits and underscore are enough: emote names have nothing else.
		// Anything else is swallowed too, so it does not end up in the chat box.
		if (character == '_' || character == '-' || Character.isLetterOrDigit(character)) {
			wavemotes$picker.type(character == '-' ? '_' : character);
		}
		return true;
	}

	/**
	 * With a reply set, Escape clears it instead of closing chat, and so does
	 * Backspace on an empty box: it is the gesture anyone who uses Discord has
	 * already learnt.
	 */
	@Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
	private void wavemotes$replyKey(int key, int scan, int modifiers,
			CallbackInfoReturnable<Boolean> cir) {
		if (wavemotes$reply == null || wavemotes$picker != null) {
			return;
		}
		if (key == 256) {
			wavemotes$cancelReply();
			cir.setReturnValue(true);
			return;
		}
		if (key == 259 && this.input.getValue().isEmpty()) {
			wavemotes$cancelReply();
			cir.setReturnValue(true);
		}
	}

	@Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
	private void wavemotes$replyClose(double mouseX, double mouseY, int button,
			CallbackInfoReturnable<Boolean> cir) {
		if (wavemotes$reply == null || wavemotes$menu != null || wavemotes$picker != null
				|| button != 0) {
			return;
		}
		if (wavemotes$reply.onClose(mouseX, mouseY, this.width, this.height)) {
			wavemotes$cancelReply();
			cir.setReturnValue(true);
		}
	}

	@Inject(method = "mouseScrolled", at = @At("HEAD"), cancellable = true)
	private void wavemotes$pickerScroll(double mouseX, double mouseY, double scrollX,
			double scrollY, CallbackInfoReturnable<Boolean> cir) {
		if (wavemotes$picker != null && wavemotes$picker.inside(mouseX, mouseY)) {
			wavemotes$picker.scroll(scrollY);
			cir.setReturnValue(true);
		}
	}

	/**
	 * Ctrl+V with an image in the clipboard sends it to chat. If what is there is
	 * text we do nothing and it pastes as usual: checking the clipboard is cheap
	 * and getting it wrong here would mean eating a normal paste.
	 */
	@Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
	private void wavemotes$pasteImage(int key, int scan, int modifiers,
			CallbackInfoReturnable<Boolean> cir) {
		if (!wavemotes$barUsable() || !WaveMotesConfig.get().uploadEnabled
				|| !Screen.isPaste(key)) {
			return;
		}
		// AWT is NOT touched here. Asking the clipboard through AWT starts the
		// Toolkit, which on Linux can sit there thinking for a good while querying
		// the clipboard owner and, on top of that, steal focus from the window: the
		// game froze and minimised when pasting text copied from chat.
		// GLFW (what Minecraft already uses) answers instantly and with no side effects.
		String clip = Minecraft.getInstance().keyboardHandler.getClipboard();
		if (clip != null && !clip.isEmpty()) {
			// There is text: it may be the path of an image (copying a file in the
			// explorer also leaves its path as text), and if it is, we send it.
			// If not, we do nothing and it pastes as usual.
			java.nio.file.Path path = ImageSources.imagePath(clip);
			if (path != null) {
				ImageSources.sendFileAsync(path);
				cir.setReturnValue(true);
			}
			return;
		}
		// No text: either the clipboard is empty, or it carries a real image.
		// Only AWT knows that, so it is checked on a separate thread.
		ImageSources.sendFromClipboard();
		cir.setReturnValue(true);
	}

	/** A video preview opens the whole video, in the browser, after the usual confirmation. */
	@org.spongepowered.asm.mixin.Unique
	private boolean wavemotes$openVideo(String id) {
		String url = ChatMedia.videoSource(id);
		if (url == null) {
			return false;
		}
		Screen self = (Screen) (Object) this;
		this.minecraft.setScreen(new ConfirmLinkScreen(ok -> {
			if (ok) {
				Util.getPlatform().openUri(url);
			}
			this.minecraft.setScreen(self);
		}, url, false));
		return true;
	}

	@Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
	private void wavemotes$openImage(double mouseX, double mouseY, int button,
			CallbackInfoReturnable<Boolean> cir) {
		// With the menu open the menu rules: the other hook handles it.
		// chatMediaEnabled is NOT checked here: a spoiler has to open even for
		// somebody who turned images off. It is checked below, for the image.
		if (wavemotes$menu != null || button != 0 || !wavemotes$barUsable()) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		ChatComponentAccessor chat = (ChatComponentAccessor) mc.gui.getChat();
		int index = chat.wavemotes$getMessageLineIndexAt(
				chat.wavemotes$screenToChatX(mouseX), chat.wavemotes$screenToChatY(mouseY));
		if (index < 0) {
			return;
		}
		List<GuiMessage.Line> lines = chat.wavemotes$trimmedMessages();
		if (index >= lines.size()) {
			return;
		}
		// A hidden spoiler wins the click: it is the only thing on that line that
		// the person cannot read yet.
		if (ChatRich.reveal(lines.get(index).content())) {
			cir.setReturnValue(true);
			return;
		}
		ChatMedia.Marker marker = WaveMotesConfig.get().chatMediaEnabled
				? ChatMedia.markerOf(lines.get(index).content()) : null;
		if (marker == null) {
			return;
		}
		// A covered spoiler picture: the first click opens it, like in Discord.
		// The next one does what a click on a picture always does.
		if (ChatMedia.reveal(marker)) {
			cir.setReturnValue(true);
			return;
		}
		if (wavemotes$openVideo(marker.id())) {
			cir.setReturnValue(true);
			return;
		}
		// If it could not be downloaded, the viewer would only show the same gap. What
		// helps is the URL: the browser on that machine can reach where the mod could not.
		if (MediaStore.get(marker.id()).state() == MediaStore.Entry.State.ERROR) {
			String url = MediaStore.urlOf(marker.id(), MediaStore.CHAT);
			if (url == null) {
				return;
			}
			Screen self = (Screen) (Object) this;
			mc.setScreen(new ConfirmLinkScreen(ok -> {
				if (ok) {
					Util.getPlatform().openUri(url);
				}
				mc.setScreen(self);
			}, url, false));
			cir.setReturnValue(true);
			return;
		}
		mc.setScreen(new MediaViewerScreen(marker.id(), (Screen) (Object) this));
		cir.setReturnValue(true);
	}
}
