package xyz.w4ve.wavemotes.client.music;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import xyz.w4ve.wavemotes.client.WaveChatScreen;
import xyz.w4ve.wavemotes.client.WaveMotesConfig;

/**
 * Putting the record where you want it.
 *
 * <p>Dragging happens here and not over the game because there is no pointer
 * while you play: a widget you can only move from a screen is the price of not
 * stealing a key for it.
 *
 * <p>The position is kept as a <b>fraction of the window</b>, not as pixels.
 * Somebody who drags it to the bottom right and then changes their GUI scale or
 * resizes the window would otherwise find it off screen, with no way back except
 * editing a file.
 */
public class HudPlacementScreen extends Screen implements WaveChatScreen {

	private final Screen parent;
	private final WaveMotesConfig config = WaveMotesConfig.get();
	private boolean dragging;
	private int grabX;
	private int grabY;

	public HudPlacementScreen(Screen parent) {
		super(Component.translatable("wavechat.music.place"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		int left = this.width / 2 - 155;
		int bottom = this.height - 52;

		addRenderableWidget(CycleButton.onOffBuilder(config.musicHudEnabled)
				.create(left, bottom, 150, 20,
						Component.translatable("wavechat.music.hud_shown"),
						(button, value) -> config.musicHudEnabled = value));

		addRenderableWidget(new AbstractSliderButton(left + 160, bottom, 150, 20,
				Component.translatable("wavechat.music.hud_opacity", config.musicHudOpacity),
				(config.musicHudOpacity - 20) / 80.0) {
			@Override
			protected void updateMessage() {
				setMessage(Component.translatable("wavechat.music.hud_opacity",
						20 + (int) Math.round(this.value * 80)));
			}

			@Override
			protected void applyValue() {
				config.musicHudOpacity = 20 + (int) Math.round(this.value * 80);
			}
		});

		addRenderableWidget(Button.builder(Component.translatable("wavechat.music.hud_reset"),
						b -> {
							config.musicHudX = 0;
							config.musicHudY = 0;
						})
				.bounds(left, this.height - 28, 150, 20).build());
		addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
				.bounds(left + 160, this.height - 28, 150, 20).build());
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		super.render(graphics, mouseX, mouseY, delta);
		graphics.drawCenteredString(this.font, this.title, this.width / 2, 16, 0xFFFFFFFF);
		graphics.drawCenteredString(this.font,
				Component.translatable("wavechat.music.place_hint"),
				this.width / 2, 30, 0xFF999999);

		int x = MusicHud.originX(this.minecraft);
		int y = MusicHud.originY(this.minecraft);
		// A frame around it, so it can be grabbed even when nothing is playing and
		// there is nothing to see.
		graphics.fill(x - 2, y - 2, x + MusicHud.width() + 2, y + MusicHud.height() + 2,
				dragging ? 0x5533AA55 : 0x33FFFFFF);
		if (MusicPlayer.isPlaying()) {
			MusicHud.render(graphics, x, y,
					Math.max(0.2F, config.musicHudOpacity / 100.0F));
		} else {
			graphics.drawString(this.font,
					Component.translatable("wavechat.music.place_empty"), x + 4,
					y + MusicHud.height() / 2 - 4, 0xFFAAAAAA);
		}
	}

	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		int x = MusicHud.originX(this.minecraft);
		int y = MusicHud.originY(this.minecraft);
		if (button == 0 && mouseX >= x - 2 && mouseX <= x + MusicHud.width() + 2
				&& mouseY >= y - 2 && mouseY <= y + MusicHud.height() + 2) {
			dragging = true;
			grabX = (int) mouseX - x;
			grabY = (int) mouseY - y;
			return true;
		}
		return super.mouseClicked(mouseX, mouseY, button);
	}

	@Override
	public boolean mouseDragged(double mouseX, double mouseY, int button,
			double deltaX, double deltaY) {
		if (!dragging) {
			return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
		}
		int maxX = Math.max(1, this.width - MusicHud.width());
		int maxY = Math.max(1, this.height - MusicHud.height());
		config.musicHudX = clamp((mouseX - grabX) / maxX);
		config.musicHudY = clamp((mouseY - grabY) / maxY);
		return true;
	}

	@Override
	public boolean mouseReleased(double mouseX, double mouseY, int button) {
		dragging = false;
		return super.mouseReleased(mouseX, mouseY, button);
	}

	private static double clamp(double value) {
		return Math.max(0.0, Math.min(1.0, value));
	}

	@Override
	public void onClose() {
		config.save();
		this.minecraft.setScreen(parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
