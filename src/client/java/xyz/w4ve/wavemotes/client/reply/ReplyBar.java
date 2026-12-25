package xyz.w4ve.wavemotes.client.reply;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/**
 * The "you are replying to" strip drawn in the gap left between chat and the
 * input bar.
 *
 * <p>The quote used to go inside the text box, with the result that the player
 * saw (and could break) the {@code ↪ Someone: … | } that is really transport
 * format. Now the box holds only what they type and the quote is attached on
 * send. What travels through chat is exactly the same as before, so anyone
 * without the mod still reads it the same.
 */
public final class ReplyBar {
	/** Height of the strip. The free gap in vanilla is more than enough. */
	public static final int HEIGHT = 12;
	/** Gap to the input box, which vanilla puts at {@code height - 12}. */
	private static final int GAP = 2;
	private static final int CLOSE_W = 10;

	private final String author;
	private final String quoted;
	private String targetId = "";
	/** Set when answering a private line: the reply leaves as a DM to them. */
	private xyz.w4ve.wavemotes.client.dm.DirectMessages.Partner privateTo;
	private final String nonce = java.util.UUID.randomUUID().toString();
	public String nonce(String body) { return java.util.UUID.nameUUIDFromBytes((nonce + body)
			.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString(); }
	public void targetId(String id) { targetId = id == null ? "" : id; }
	public String targetId() { return targetId; }
	public void privateTo(xyz.w4ve.wavemotes.client.dm.DirectMessages.Partner partner) { privateTo = partner; }
	public xyz.w4ve.wavemotes.client.dm.DirectMessages.Partner privateTo() { return privateTo; }
	public boolean isPrivate() { return privateTo != null; }

	public ReplyBar(String author, String quoted) {
		this.author = author;
		this.quoted = quoted == null ? "" : quoted;
	}

	public String author() {
		return author;
	}

	public String quoted() {
		return quoted;
	}

	public static int top(int screenHeight) {
		return screenHeight - 12 - GAP - HEIGHT;
	}

	/** Width taken up, for the hit test of the X and to avoid painting too much. */
	private int width(Font font, int screenWidth) {
		int wanted = 6 + font.width(label()) + 4 + CLOSE_W;
		return Math.min(screenWidth - 8, wanted);
	}

	private Component label() {
		String text = Component.translatable(isPrivate() ? "wavechat.reply.replying_privately"
				: "wavechat.reply.replying_to", author, quoted).getString();
		return ChatReply.quote(text.startsWith(ChatReply.ARROW) ? text.substring(ChatReply.ARROW.length()).stripLeading() : text);
	}

	public void render(GuiGraphics g, Font font, int screenWidth, int screenHeight,
			int mouseX, int mouseY) {
		int y = top(screenHeight);
		int w = width(font, screenWidth);
		int x = 2;
		g.fill(x, y, x + w, y + HEIGHT, 0x90000000);
		// Side bar in the mod colour: it stands apart from a chat line.
		g.fill(x, y, x + 1, y + HEIGHT, 0xFF777777);
		int textW = w - 6 - 4 - CLOSE_W;
		var text = font.split(label(), Math.max(8, textW));
		if (!text.isEmpty()) g.drawString(font, text.getFirst(), x + 5, y + 2, 0xFFAAAAAA, false);
		boolean hover = onClose(mouseX, mouseY, screenWidth, screenHeight);
		int cx = x + w - CLOSE_W;
		g.drawString(font, "x", cx + 2, y + 2, hover ? 0xFFFFFFFF : 0xFF888888, false);
	}

	/** True if the click landed on the cancel X. */
	public boolean onClose(double mouseX, double mouseY, int screenWidth, int screenHeight) {
		int y = top(screenHeight);
		int right = 2 + width(net.minecraft.client.Minecraft.getInstance().font, screenWidth);
		return mouseY >= y && mouseY < y + HEIGHT
				&& mouseX >= right - CLOSE_W && mouseX < right;
	}
}
