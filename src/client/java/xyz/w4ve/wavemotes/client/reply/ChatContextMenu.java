package xyz.w4ve.wavemotes.client.reply;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * The menu that pops up on right clicking a chat line.
 *
 * <p>It is not a separate screen: it is drawn over the open chat and closes on
 * picking something or clicking outside. That way you do not lose whatever you
 * were typing, which is exactly what you expect when going to reply to something.
 */
public final class ChatContextMenu {
	private static final int PAD = 4;
	private static final int ROW = 12;
	private static final int BG = 0xF0101010;
	private static final int BORDER = 0x80808080;

	/** One menu option: its text and what it does. */
	public record Item(Component label, Runnable action) {}

	private final List<Item> items = new ArrayList<>();
	private final int x;
	private final int y;
	private final int width;

	public ChatContextMenu(int x, int y, Font font, List<Item> items) {
		this.items.addAll(items);
		int w = 0;
		for (Item it : this.items) {
			w = Math.max(w, font.width(it.label()));
		}
		this.width = w + PAD * 2;
		this.x = x;
		this.y = y - height();
	}

	public int height() {
		return items.size() * ROW + PAD * 2;
	}

	public boolean isEmpty() {
		return items.isEmpty();
	}

	public void render(GuiGraphics g, Font font, int mouseX, int mouseY) {
		// At depth 400, same as the vanilla tooltips. GuiGraphics does not draw in
		// the order it is called: it groups and sorts by Z on flush, so the chat text
		// (which sits high) was eating the menu even though the menu was requested
		// afterwards.
		g.pose().pushPose();
		g.pose().translate(0.0F, 0.0F, 400.0F);
		try {
			draw(g, font, mouseX, mouseY);
		} finally {
			g.pose().popPose();
			// Without this, what has piled up would mix with whatever comes next.
			g.flush();
		}
	}

	private void draw(GuiGraphics g, Font font, int mouseX, int mouseY) {
		g.fill(x, y, x + width, y + height(), BG);
		g.fill(x, y, x + width, y + 1, BORDER);
		g.fill(x, y + height() - 1, x + width, y + height(), BORDER);
		g.fill(x, y, x + 1, y + height(), BORDER);
		g.fill(x + width - 1, y, x + width, y + height(), BORDER);

		for (int i = 0; i < items.size(); i++) {
			int rowY = y + PAD + i * ROW;
			boolean hover = hovering(mouseX, mouseY, i);
			if (hover) {
				g.fill(x + 1, rowY - 2, x + width - 1, rowY + ROW - 3, 0x40FFFFFF);
			}
			g.drawString(font, items.get(i).label(), x + PAD, rowY,
					hover ? 0xFFFFFFFF : 0xFFCCCCCC, false);
		}
	}

	private boolean hovering(int mouseX, int mouseY, int index) {
		int rowY = y + PAD + index * ROW;
		return mouseX >= x && mouseX < x + width && mouseY >= rowY - 2 && mouseY < rowY + ROW - 3;
	}

	/** True if the click landed inside (and whatever it was has already run). */
	public boolean click(double mouseX, double mouseY) {
		for (int i = 0; i < items.size(); i++) {
			if (hovering((int) mouseX, (int) mouseY, i)) {
				items.get(i).action().run();
				return true;
			}
		}
		return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height();
	}
}
