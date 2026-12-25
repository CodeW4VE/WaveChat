package xyz.w4ve.wavemotes.client.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.util.FormattedCharSequence;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import xyz.w4ve.wavemotes.client.EmoteCatalog;
import xyz.w4ve.wavemotes.client.dm.DirectMessagesScreen;
import xyz.w4ve.wavemotes.client.media.AnimatedEmotes;
import xyz.w4ve.wavemotes.client.media.MediaStore;

/** Immediate rendering of :shortcode: when the second ':' is closed. */
@Mixin(EditBox.class)
public abstract class EditBoxMixin {
    @org.spongepowered.asm.mixin.Unique private long wavemotes$emoteInsertedAt;
	@Inject(method="setValue",at=@At("HEAD"))
    private void wavemotes$animateAddedGlyph(String value,CallbackInfo ci){
        EditBox box=(EditBox)(Object)this;
        long before=box.getValue().codePoints().filter(cp->Character.getType(cp)==Character.PRIVATE_USE).count();
        long after=value.codePoints().filter(cp->Character.getType(cp)==Character.PRIVATE_USE).count();
        if(after>before)wavemotes$emoteInsertedAt=System.nanoTime();
    }
	/** With the emote picker open, typing filters it instead of writing here. */
	@Inject(method = "charTyped", at = @At("HEAD"), cancellable = true)
	private void wavemotes$pickerChars(char character, int modifiers,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
		if (Minecraft.getInstance().screen instanceof xyz.w4ve.wavemotes.client.reply.PickerTyping host
				&& host.wavechat$pickerChar(character)) {
			cir.setReturnValue(true);
		}
	}

    @Inject(method = "insertText", at = @At("TAIL"))
	private void wavemotes$expandClosedShortcode(String inserted, CallbackInfo ci) {
		if (inserted == null || inserted.indexOf(':') < 0) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		if (!(mc.screen instanceof ChatScreen) && !(mc.screen instanceof DirectMessagesScreen)) {
			return;
		}
		EditBox box = (EditBox) (Object) this;
		int cursor = box.getCursorPosition();
		String value = box.getValue();
		String before = value.substring(0, Math.min(cursor, value.length()));
		// The chat box can hold a command: only its free text (/msg Pyra :sob:)
		// expands, never a name or a coordinate. A DM is always plain text.
		String expanded = mc.screen instanceof ChatScreen
				? EmoteCatalog.expandOutgoing(before)
				: EmoteCatalog.expandChatShortcodes(before);
		if (expanded.equals(before)) {
			return;
		}
		box.setValue(expanded + value.substring(Math.min(cursor, value.length())));
		box.setCursorPosition(expanded.length());
        wavemotes$emoteInsertedAt=System.nanoTime();
	}

	/**
	 * Emoji in colour in the chat and DM boxes, the same as in the message they
	 * will become. Any other box in the game (a sign, an anvil, a command block)
	 * stays in the default font: see EmojiFont.
	 */
	@org.spongepowered.asm.mixin.Unique
	private static FormattedCharSequence wavemotes$emoji(FormattedCharSequence text) {
		Minecraft mc = Minecraft.getInstance();
		return mc.screen instanceof ChatScreen || mc.screen instanceof DirectMessagesScreen
				? xyz.w4ve.wavemotes.client.EmojiFont.apply(text) : text;
	}

	/** Paints the emote marks prepared by the chat box formatter. */
	@Redirect(
			method = "renderWidget",
			at = @At(value = "INVOKE",
					target = "Lnet/minecraft/client/gui/GuiGraphics;drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;III)I"))
	private int wavemotes$drawExternalPreview(GuiGraphics graphics, Font font,
			FormattedCharSequence text, int x, int y, int color) {
		MediaStore.pumpUploads();
		text = wavemotes$emoji(text);
		float progress=xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.entrance(wavemotes$emoteInsertedAt,System.nanoTime());
        int drawn = AnimatedEmotes.drawIntroduced(graphics, font, text, x, y, color,progress);
		return drawn >= 0 ? drawn : graphics.drawString(font, text, x, y, color);
	}
}
