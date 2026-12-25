package xyz.w4ve.wavemotes.client.dm;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/**
 * The red "you have unread messages" badge.
 *
 * <p>A little red circle with a {@code !} stuck to the corner of a button, like
 * in any messaging app. The number is drawn when it fits (up to 9) and the
 * {@code !} when there are more: the dot has to read at a glance, not be an
 * exact counter.
 *
 * <p>The drawing lives apart from the button because the same badge is used by
 * the pause menu and by the chat bar button, which are two very different places.
 */
public final class UnreadBadge {
	private UnreadBadge() {}

	private static final int SIZE = 9;

	/** {@code rightX} and {@code topY} are the top right corner of the button. */
	public static void draw(GuiGraphics g, Font font, int rightX, int topY, int unread) {
		if (unread <= 0) {
			return;
		}
		int x = rightX - SIZE + 3;
		int y = topY - 3;
		// Dark outline so it stands out against any background, then the red on top.
		g.fill(x - 1, y - 1, x + SIZE + 1, y + SIZE + 1, 0xFF200000);
		g.fill(x, y, x + SIZE, y + SIZE, 0xFFD03030);
		g.fill(x + 1, y + 1, x + SIZE - 1, y + 2, 0xFFF06060);
		String label = unread > 9 ? "!" : Integer.toString(unread);
		g.drawString(font, label, x + (SIZE - font.width(label)) / 2 + 1, y + 1,
				0xFFFFFFFF, false);
	}
}
