package xyz.w4ve.wavemotes.client.mixin;

import net.minecraft.client.Screenshot;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import xyz.w4ve.wavemotes.client.WaveMotesConfig;
import xyz.w4ve.wavemotes.client.upload.ScreenshotToast;
import xyz.w4ve.wavemotes.client.upload.ScreenshotShelf;

import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * On taking a screenshot, offer to send it to chat without opening any menu.
 *
 * <p>Before you had to go into {@code /wc} and find it in the panel. You press
 * F2 and what you want is to send it, not to navigate.
 *
 * <p>There is no need to work out the path ourselves: the vanilla message
 * ("Saved screenshot as ...") carries a {@code ClickEvent} of type OPEN_FILE
 * with the absolute path inside, so we take it from there. If Mojang stops
 * putting it in, the toast simply does not appear and nothing breaks.
 */
@Mixin(Screenshot.class)
public class ScreenshotMixin {
	@ModifyVariable(method = "_grab", at = @At("HEAD"), argsOnly = true, index = 3)
	private static Consumer<Component> wavemotes$offerToSend(Consumer<Component> original) {
		return message -> {
			original.accept(message);
			if (!WaveMotesConfig.get().screenshotUiEnabled()) {
				return;
			}
			String path = pathOf(message);
			if (path == null) {
				return;
			}
			// The callback can come from the thread that saves the screenshot. All the
			// UI returns to the client thread before touching the toast manager.
			Minecraft client = Minecraft.getInstance();
			client.execute(() -> {
				Path shot = Path.of(path);
				ScreenshotShelf.add(shot);
				client.getToasts().addToast(new ScreenshotToast(shot));
			});
			// A chat message cannot call our code, but it can fire a client command,
			// and that one opens the composer.
			Component send = Component.translatable("wavechat.shot.send")
					.withStyle(s -> s.withUnderlined(true)
							.withColor(net.minecraft.ChatFormatting.AQUA)
							.withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,
									"/wcsend " + path)));
			original.accept(Component.translatable("wavechat.shot.prompt", send));
		};
	}

	/** The path vanilla hid in the ClickEvent of the message, or null. */
	private static String pathOf(Component message) {
		String[] found = {null};
		message.visit((style, text) -> {
			ClickEvent click = style.getClickEvent();
			if (found[0] == null && click != null
					&& click.getAction() == ClickEvent.Action.OPEN_FILE) {
				found[0] = click.getValue();
			}
			return Optional.empty();
		}, Style.EMPTY);
		return found[0];
	}
}
