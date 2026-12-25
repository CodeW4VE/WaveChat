package xyz.w4ve.wavemotes.client.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.Inject;

import xyz.w4ve.wavemotes.client.WaveMotesConfig;
import xyz.w4ve.wavemotes.client.media.AnimatedEmotes;
import xyz.w4ve.wavemotes.client.media.ChatMedia;
import xyz.w4ve.wavemotes.client.media.ChatMediaRenderer;
import xyz.w4ve.wavemotes.client.media.ChatImageControls;
import xyz.w4ve.wavemotes.client.media.MediaStore;
import xyz.w4ve.wavemotes.client.reply.ChatLinks;
import xyz.w4ve.wavemotes.client.music.JamInvite;
import xyz.w4ve.wavemotes.client.reply.ChatRich;
import xyz.w4ve.wavemotes.client.reply.ChatReply;
import xyz.w4ve.wavemotes.client.reply.ChatEdit;
import xyz.w4ve.wavemotes.client.reply.NotificationSound;
import xyz.w4ve.wavemotes.client.reply.RichTags;
import xyz.w4ve.wavemotes.client.WaveChatScope;
import xyz.w4ve.wavemotes.client.ScopeHint;

/**
 * Images and GIFs inside chat.
 *
 * <p>Two hooks, both tiny:
 * <ol>
 * <li>when a message comes in, the {@code [img:...]} token is turned into
 * marker lines (see {@link ChatMedia});</li>
 * <li>when a line is drawn, if it carries a mark the image slice is painted
 * instead of the text.</li>
 * </ol>
 * With own chat enabled, the render hook delegates to MinecraftChatRenderer.
 * This class retains the native decoration path for the compatibility switch.
 */
@Mixin(ChatComponent.class)
public abstract class ChatComponentMixin {
	@org.spongepowered.asm.mixin.Unique private Component wavemotes$rawIncoming;
	@Shadow @Final private Minecraft minecraft;
	@Shadow @Final private java.util.List<GuiMessage> allMessages;

	@Shadow private void refreshTrimmedMessages() {
		throw new AssertionError();
	}

	@Shadow private int getLineHeight() {
		throw new AssertionError();
	}

	@ModifyVariable(
			method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/GuiMessageTag;)V",
			at = @At("HEAD"), argsOnly = true, index = 1)
	private Component wavemotes$expandMedia(Component original) {
		// Emoji in colour only here, in chat, and not in the whole game: see
		// EmojiFont. It goes on last so every decorator below works on the text
		// it always did.
		return xyz.w4ve.wavemotes.client.EmojiFont.apply(wavemotes$decorate(original));
	}

	@org.spongepowered.asm.mixin.Unique
	private Component wavemotes$decorate(Component original) {
		if (xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.active())
			xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.anchorScroll();
		wavemotes$rawIncoming = original;
		WaveMotesConfig cfg = WaveMotesConfig.get();
		// Outside the listed servers the message is returned untouched: no images,
		// no quotes, no links, no mentions. See WaveChatScope.
		if (original == null) {
			return original;
		}
		if (xyz.w4ve.wavemotes.client.hub.NativeIdentity.announced()) return original;
		if (!WaveChatScope.active()) {
			// Off, but if WaveChat tokens are coming through here then this server DOES
			// have the bridge behind it: we offer to turn it on. See ScopeHint.
			ScopeHint.inspect(original.getString());
			return original;
		}
		if(original.getStyle().getInsertion()!=null && original.getStyle().getInsertion().startsWith("wc:private:"))return original;
        Component message = original;
		try {
			ChatEdit.Notice edit = ChatEdit.noticeOf(message.getString());
			if (edit != null) {
				Component previousMessage = null;
				// allMessages keeps the newest first. The identifier lets us replace the
				// edited message exactly, even if the author has spoken since.
				for (int i = 0; i < allMessages.size(); i++) {
					Component candidate = allMessages.get(i).content();
					String previous = candidate.getString();
					String previousAuthor = ChatReply.authorOf(previous);
					String originalBody = ChatReply.wireBodyOf(previous);
					if (xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.active()) {
						for (var entry : xyz.w4ve.wavemotes.client.chat.ChatTimeline.LIVE.entries()) {
							if (entry.message == allMessages.get(i)) {
								originalBody = ChatReply.wireBodyOf(entry.raw.getString());
								break;
							}
						}
					}
					boolean sameMessage = edit.fingerprint() == null
							|| edit.fingerprint().equals(ChatEdit.fingerprint(
									originalBody));
					if (previousAuthor != null && previousAuthor.equalsIgnoreCase(edit.author())
							&& sameMessage) {
						previousMessage = candidate;
						allMessages.remove(i);
						refreshTrimmedMessages();
						break;
					}
				}
				message = ChatEdit.displayed(edit, previousMessage);
			}
			// Mentions are painted even with images off: they are text and cost nothing.
			String selfName = minecraft.getUser().getName();
			if ((cfg.richTagsEnabled && RichTags.mentionsSelf(message))
					|| ChatReply.repliesTo(message.getString(), selfName)) {
				wavemotes$ping();
			}
			// Labels, markdown and spoilers. It goes first because it is the only
			// decorator that removes characters: everything after it (mentions,
			// links, image tokens) works over the text that will really be drawn.
			message = ChatRich.decorate(message);
			// The listening invitation. After ChatRich, which is the one that removes
			// characters, and before the image tokens, which are found by position.
			message = JamInvite.decorate(message);
			if (cfg.richTagsEnabled) {
				message = RichTags.decorate(message);
			}
			// Links are text too: they go before the chatMediaEnabled cutoff and before
			// expand, which locates the tokens by position over the plain text
			// (decorating does not move a single character, only the Style).
			message = ChatLinks.decorate(ChatReply.decorate(message));
			if (!cfg.chatMediaEnabled) {
				return message;
			}
			ChatComponent self = (ChatComponent) (Object) this;
			int chatWidth = Mth.floor(self.getWidth() / self.getScale());
			// The reply quote first (it adds a line), then the images: the other way
			// round, the quote would split the marker lines.
			Component withReply = message;
			return ChatMedia.expand(withReply, chatWidth, getLineHeight(),
					cfg.mediaScalePercent, cfg.mediaMaxLines);
		} catch (Exception e) {
			return message;
		}
	}

	@Inject(method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/GuiMessageTag;)V", at = @At("TAIL"))
	private void wavemotes$rememberMessage(Component message, net.minecraft.network.chat.MessageSignature signature,
			net.minecraft.client.GuiMessageTag tag, CallbackInfo ci) {
		if (!allMessages.isEmpty()) xyz.w4ve.wavemotes.client.chat.ChatTimeline.LIVE.add(
				allMessages.get(0), wavemotes$rawIncoming == null ? message : wavemotes$rawIncoming);
	}

    // Our gaps are shorter than a line: answer "which row is here" ourselves. require=0 so a
    // version that renamed it still loads (rows then line up as before, gaps a line tall).
    @Inject(method="getMessageLineIndexAt",at=@At("HEAD"),cancellable=true,require=0)
    private void wavemotes$ownRowAt(double chatX,double chatY,org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Integer> cir){
        if(xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.active())cir.setReturnValue(xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.lineIndexAt(chatX,chatY));
    }

    @Inject(method="getClickedComponentStyleAt",at=@At("HEAD"),cancellable=true)
    private void wavemotes$ownStyle(double x,double y,org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.network.chat.Style> cir){
        if(xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.active())cir.setReturnValue(xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.styleAt(x,y));
    }

	/**
	 * Native chat edits Minecraft's history in place and then refreshes it: that is the
	 * moment WaveChat's own renderer learns what changed (see ChatTimeline.mirror).
	 */
	@Inject(method = "refreshTrimmedMessages", at = @At("TAIL"))
	private void wavemotes$mirrorNative(CallbackInfo ci) {
		if (xyz.w4ve.wavemotes.client.hub.NativeIdentity.announced())
			xyz.w4ve.wavemotes.client.chat.ChatTimeline.LIVE.mirror(allMessages,
					xyz.w4ve.wavemotes.client.chat.NativeChatProjection::createdAt);
	}

	@Inject(method = "clearMessages", at = @At("HEAD"), cancellable = true)
	private void wavemotes$clearOwnHistory(boolean clearRecent, CallbackInfo ci) {
		// /server behind a proxy: vanilla would wipe chat here (Hugo, 17-dic).
		if (xyz.w4ve.wavemotes.client.chat.ServerSwitch.keepChat()) {
			ci.cancel();
			return;
		}
		xyz.w4ve.wavemotes.client.chat.ChatTimeline.LIVE.clear();
		xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.invalidate();
	}

	/** Aviso corto cuando te nombran o te responden. */
	private void wavemotes$ping() {
		NotificationSound.playConfigured();
	}

	@Inject(method = "render", at = @At("HEAD"), cancellable = true)
	private void wavemotes$pumpUploads(GuiGraphics graphics, int tickCount, int mouseX, int mouseY,
			boolean focused, CallbackInfo ci) {
		WaveMotesConfig cfg = WaveMotesConfig.get();
		if (xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.active()) {
			xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.render(graphics, tickCount, mouseX, mouseY, focused);
			ci.cancel();
			return;
		}
		// Even with images off: the animated emotes use the same cache.
		if (cfg.chatMediaEnabled || cfg.animatedEmotesEnabled) {
			MediaStore.pumpUploads();
		}
	}

	@Inject(method = "refreshTrimmedMessages", at = @At("TAIL"))
	private void wavemotes$reapplyImageChoices(CallbackInfo ci) {
		ChatImageControls.reapply(((ChatComponentAccessor) this).wavemotes$trimmedMessages(),
				getLineHeight());
	}

	@Redirect(
			method = "render",
			at = @At(value = "INVOKE",
					target = "Lnet/minecraft/client/gui/GuiGraphics;drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;III)I"))
	private int wavemotes$drawLine(GuiGraphics graphics, Font font, FormattedCharSequence text,
			int x, int y, int color) {
		// Spoilers are scrambled here, at draw time, so that clicking one can undo
		// it without chat having to decorate the message again.
		text = ChatRich.mask(text);
		// Animated emotes: the line is drawn in pieces, with the GIF in the glyph
		// gap. Returns -1 when there is none, which is the normal case.
		int drawn = AnimatedEmotes.draw(graphics, font, text, x, y, color);
		if (drawn >= 0) {
			return drawn;
		}
		if (WaveMotesConfig.get().chatMediaEnabled) {
			ChatMedia.Marker marker = ChatMedia.markerOf(text);
			if (marker != null) {
				int lineHeight = getLineHeight();
				// Chat passes the text Y; the top edge of the line comes from undoing the
				// same offset that ChatComponent.render applies.
				double spacing = this.minecraft.options.chatLineSpacing().get();
				int offset = (int) Math.round(-8.0 * (spacing + 1.0) + 4.0 * spacing);
				int sliceTop = y - offset - lineHeight;
				float alpha = ((color >>> 24) & 0xFF) / 255.0F;
				ChatMediaRenderer.draw(graphics, marker, x, sliceTop, lineHeight, alpha);
				return x;
			}
		}
		return graphics.drawString(font, text, x, y, color);
	}
}
