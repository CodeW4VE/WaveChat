package xyz.w4ve.wavemotes.client.music;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

/** Transport controls drawn in GUI pixels, independent of chat emoji fonts. */
public final class MusicControlButton extends Button {

	public enum Icon { PREVIOUS, REWIND, PLAY, PAUSE, NEXT, STOP, FORWARD }

	private Icon icon;

	public MusicControlButton(int x, int y, Icon icon, String label, OnPress action) {
		super(x, y, 24, 20, Component.translatable(label), action, DEFAULT_NARRATION);
		setIcon(icon, label);
	}

	public void setIcon(Icon icon, String label) {
		if (this.icon == icon) return;
		this.icon = icon;
		setMessage(Component.translatable(label));
		setTooltip(Tooltip.create(getMessage()));
	}

	@Override
	public void renderString(GuiGraphics graphics, Font font, int color) {
		int x = getX() + getWidth() / 2;
		int y = getY() + getHeight() / 2;
		switch (icon) {
			case PLAY -> triangle(graphics, x - 3, y - 4, 5, false, color);
			case PAUSE -> {
				graphics.fill(x - 4, y - 4, x - 1, y + 5, color);
				graphics.fill(x + 1, y - 4, x + 4, y + 5, color);
			}
			case STOP -> graphics.fill(x - 4, y - 4, x + 4, y + 4, color);
			case PREVIOUS, NEXT -> {
				boolean left = icon == Icon.PREVIOUS;
				triangle(graphics, x - 3, y - 4, 5, left, color);
				int bar = left ? x - 5 : x + 3;
				graphics.fill(bar, y - 4, bar + 2, y + 5, color);
			}
			case REWIND, FORWARD -> {
				boolean left = icon == Icon.REWIND;
				triangle(graphics, x - 5, y - 5, 3, left, color);
				triangle(graphics, x + 1, y - 5, 3, left, color);
				// Tiny pixel digits keep the ten-second jumps distinct from skip.
				graphics.fill(x - 4, y + 1, x - 2, y + 2, color);
				graphics.fill(x - 3, y + 1, x - 2, y + 6, color);
				graphics.fill(x - 4, y + 5, x - 1, y + 6, color);
				graphics.fill(x + 1, y + 1, x + 4, y + 2, color);
				graphics.fill(x + 1, y + 5, x + 4, y + 6, color);
				graphics.fill(x + 1, y + 2, x + 2, y + 5, color);
				graphics.fill(x + 3, y + 2, x + 4, y + 5, color);
			}
		}
	}

	private static void triangle(GuiGraphics graphics, int x, int y, int size,
			boolean left, int color) {
		for (int column = 0; column < size; column++) {
			int inset = left ? size - column - 1 : column;
			graphics.fill(x + column, y + inset, x + column + 1,
					y + size * 2 - 1 - inset, color);
		}
	}
}
