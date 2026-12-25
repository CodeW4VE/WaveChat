package xyz.w4ve.wavemotes.client.mixin;

import com.mojang.brigadier.suggestion.Suggestion;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.Rect2i;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import xyz.w4ve.wavemotes.client.ExternalEmoteSuggestion;
import xyz.w4ve.wavemotes.client.LabeledSuggestion;
import xyz.w4ve.wavemotes.client.media.AnimatedEmotes;
import xyz.w4ve.wavemotes.client.media.MediaStore;

import java.util.List;

/** Keeps the cursor on the inserted alias, not on the long popup label. */
@Mixin(targets = "net.minecraft.client.gui.components.CommandSuggestions$SuggestionsList")
public abstract class SuggestionsListMixin {
	@Shadow @Final private Rect2i rect;
	@Shadow @Final private List<Suggestion> suggestionList;
	@Shadow private int offset;

	@Redirect(
			method = "useSuggestion",
			at = @At(value = "INVOKE",
					target = "Lcom/mojang/brigadier/suggestion/Suggestion;getText()Ljava/lang/String;"))
	private String wavemotes$insertedLength(Suggestion suggestion) {
		return suggestion instanceof LabeledSuggestion labeled
				? labeled.insertion() : suggestion.getText();
	}

	/** Replaces the internal token with thumbnail + :name: in the row. */
	@Redirect(
			method = "render",
			at = @At(value = "INVOKE",
					target = "Lnet/minecraft/client/gui/GuiGraphics;drawString(Lnet/minecraft/client/gui/Font;Ljava/lang/String;III)I"))
	private int wavemotes$drawExternalSuggestion(GuiGraphics graphics, Font font,
			String text, int x, int y, int color) {
		int row = (y - (this.rect.getY() + 2)) / 12;
		int index = this.offset + row;
		if (row >= 0 && index >= 0 && index < this.suggestionList.size()
				&& this.suggestionList.get(index) instanceof ExternalEmoteSuggestion external) {
			MediaStore.pumpUploads();
			graphics.flush();
			AnimatedEmotes.drawSavedThumbnail(graphics, external.file(), x, y - 1, 10, 10);
			return graphics.drawString(font, ":" + external.name() + ":", x + 12, y, color);
		}
		return graphics.drawString(font, text, x, y, color);
	}
}
