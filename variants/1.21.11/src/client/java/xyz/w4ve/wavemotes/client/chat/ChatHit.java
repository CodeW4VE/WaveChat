package xyz.w4ve.wavemotes.client.chat;

import java.util.List;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.ChatVisiblity;
import xyz.w4ve.wavemotes.client.mixin.ChatComponentAccessor;

/**
 * Where the pointer is on the chat, for 1.21.11.
 *
 * <p>Up to 1.21.10 ChatComponent answered this itself (screenToChatX/Y,
 * getMessageLineIndexAt, getClickedComponentStyleAt). 1.21.11 dropped them when
 * the chat started drawing through ChatGraphicsAccess, so the same arithmetic
 * lives here, copied from the 1.21.10 bytecode, and the rest of the mod keeps
 * asking the same questions.
 */
public final class ChatHit {
	private ChatHit() {}

	/** Set while ChatLineDrawMixin hands a line back to vanilla, so it does not catch it again. */
	public static boolean redrawing;

	private static Minecraft mc() {
		return Minecraft.getInstance();
	}

	private static ChatComponentAccessor chat() {
		return (ChatComponentAccessor) mc().gui.getChat();
	}

	public static double scale() {
		return mc().options.chatScale().get();
	}

	public static int width() {
		return ChatComponent.getWidth(mc().options.chatWidth().get());
	}

	public static double chatX(double x) {
		return x / scale() - 4.0;
	}

	public static double chatY(double y) {
		double fromBottom = mc().getWindow().getGuiScaledHeight() - y - 40.0;
		return fromBottom / (scale() * chat().wavemotes$getLineHeight());
	}

	/** Index into trimmedMessages, or -1 off the chat or while it is closed. */
	public static int lineAt(double chatX, double chatY) {
		Minecraft mc = mc();
		if (!(mc.screen instanceof ChatScreen)
				|| mc.options.chatVisibility().get() == ChatVisiblity.HIDDEN) {
			return -1;
		}
		if (chatX < -4.0 || chatX > Mth.floor(width() / scale())) {
			return -1;
		}
		// WaveChat's own chat has gaps shorter than a line: it knows where each row sits.
		if (MinecraftChatRenderer.active()) {
			return MinecraftChatRenderer.lineIndexAt(chatX, chatY);
		}
		ChatComponentAccessor chat = chat();
		List<GuiMessage.Line> lines = chat.wavemotes$trimmedMessages();
		int shown = Math.min(mc.gui.getChat().getLinesPerPage(), lines.size());
		if (chatY >= 0.0 && chatY < shown) {
			int index = Mth.floor(chatY + chat.wavemotes$scrollbarPos());
			if (index >= 0 && index < lines.size()) {
				return index;
			}
		}
		return -1;
	}

	/** Any style under the pointer, clickable or not, like getClickedComponentStyleAt. */
	public static Style styleAt(double x, double y) {
		if (MinecraftChatRenderer.active()) {
			return MinecraftChatRenderer.styleAt(x, y);
		}
		double chatX = chatX(x);
		int index = lineAt(chatX, chatY(y));
		List<GuiMessage.Line> lines = chat().wavemotes$trimmedMessages();
		if (index < 0 || index >= lines.size()) {
			return null;
		}
		return styleAtWidth(lines.get(index).content(), Mth.floor(chatX));
	}

	/** StringSplitter.componentStyleAtWidth, gone in 1.21.11. */
	public static Style styleAtWidth(FormattedCharSequence text, int x) {
		var splitter = mc().font.getSplitter();
		float[] left = {x};
		Style[] hit = {null};
		text.accept((index, style, codePoint) -> {
			left[0] -= splitter.stringWidth(FormattedCharSequence.codepoint(codePoint, style));
			if (left[0] >= 0) {
				return true;
			}
			hit[0] = style;
			return false;
		});
		return hit[0];
	}
}
