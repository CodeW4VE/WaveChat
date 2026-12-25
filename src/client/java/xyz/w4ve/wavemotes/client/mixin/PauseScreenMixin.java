package xyz.w4ve.wavemotes.client.mixin;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import xyz.w4ve.wavemotes.client.dm.DirectMessages;
import xyz.w4ve.wavemotes.client.WaveChatScope;
import xyz.w4ve.wavemotes.client.dm.DirectMessagesScreen;
import xyz.w4ve.wavemotes.client.dm.UnreadBadge;
import xyz.w4ve.wavemotes.client.music.MusicScreen;

/**
 * DM and Music buttons in the pause menu.
 *
 * <p>They go in a corner and not inside the vanilla grid: putting them in the
 * grid moves every button people already have in muscle memory, and besides
 * the grid is already built by the time this hook runs.
 *
 * <p>Music sits above Messages, in the same column, because it is reached the
 * same way and for the same kind of reason: something that is running while you
 * play and you occasionally want to look at.
 */
@Mixin(PauseScreen.class)
public abstract class PauseScreenMixin extends Screen {
	private static final int WIDTH = 60;
	private static final int HEIGHT = 20;

	private Button wavemotes$dmButton;

	protected PauseScreenMixin() {
		super(null);
	}

	@Inject(method = "init", at = @At("TAIL"))
	private void wavemotes$addDmButton(CallbackInfo ci) {
		if (!WaveChatScope.active()) {
			return;
		}
		wavemotes$dmButton = addRenderableWidget(Button.builder(
						Component.translatable("wavechat.dm.button"),
						b -> this.minecraft.setScreen(
								new DirectMessagesScreen((Screen) (Object) this)))
				.bounds(this.width - WIDTH - 6, this.height - HEIGHT - 6, WIDTH, HEIGHT)
				.build());
		addRenderableWidget(Button.builder(
						Component.translatable("wavechat.music.button"),
						b -> this.minecraft.setScreen(new MusicScreen((Screen) (Object) this)))
				.bounds(this.width - WIDTH - 6, this.height - HEIGHT * 2 - 10, WIDTH, HEIGHT)
				.build());
	}

	@Inject(method = "render", at = @At("TAIL"))
	private void wavemotes$renderBadge(GuiGraphics g, int mouseX, int mouseY, float delta,
			CallbackInfo ci) {
		if (wavemotes$dmButton == null) {
			return;
		}
		UnreadBadge.draw(g, this.font, wavemotes$dmButton.getX() + WIDTH,
				wavemotes$dmButton.getY(), DirectMessages.unreadCount());
	}
}
