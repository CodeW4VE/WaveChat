package xyz.w4ve.wavemotes.client.reply;

import net.minecraft.client.GuiMessage;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import xyz.w4ve.wavemotes.client.chat.ChatTimeline;
import xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer;
import xyz.w4ve.wavemotes.client.dm.DirectMessages;
import xyz.w4ve.wavemotes.client.mixin.ChatComponentAccessor;

import java.util.ArrayList;
import java.util.List;

/**
 * A chat message that can be answered, whichever way it was picked: right
 * click, Shift + right click or Shift + Up/Down.
 *
 * <p>A public line answers in public, with its quote. A private line
 * ({@code wc:private:<id>}) answers in private: the reply goes out as a DM to
 * whoever is on the other side and never touches public chat, because quoting a
 * whisper in public would be leaking it.
 *
 * @param author    name shown in the bar
 * @param quoted    what is being answered, for the bar
 * @param messageId Discord id of a public line, when known (threaded reply)
 * @param privateTo the other side of a private line, or null for a public one
 * @param key       the timeline entry or vanilla message, to find it again
 */
public record ReplyTarget(String author, String quoted, String messageId,
		DirectMessages.Partner privateTo, Object key) {

	private static final String PRIVATE = "wc:private:";

	public boolean isPrivate() {
		return privateTo != null;
	}

	/**
	 * Where Shift + Up/Down goes from {@code current} (-1: nothing picked) in a
	 * list of {@code size}, newest first. Up stops at the oldest instead of
	 * wrapping round, so holding it never jumps back to the bottom; Down from the
	 * newest returns -1, which lets the reply go.
	 */
	public static int step(int current, int size, boolean up) {
		if (size <= 0) {
			return -1;
		}
		if (current >= size) {
			current = -1; // the picked one vanished: start again from the newest
		}
		if (up) {
			return Math.min(current + 1, size - 1);
		}
		return current < 0 ? -1 : current - 1;
	}

	/** Everything in chat that can be answered, newest first. */
	public static List<ReplyTarget> newestFirst() {
		List<ReplyTarget> out = new ArrayList<>();
		if (MinecraftChatRenderer.active()) {
			for (ChatTimeline.Entry entry : ChatTimeline.LIVE.entries()) {
				ReplyTarget target = of(entry);
				if (target != null) {
					out.add(target);
				}
			}
			return out;
		}
		ChatComponentAccessor chat = (ChatComponentAccessor) Minecraft.getInstance().gui.getChat();
		for (GuiMessage message : chat.wavemotes$allMessages()) {
			ReplyTarget target = of(message);
			if (target != null) {
				out.add(target);
			}
		}
		return out;
	}

	public static ReplyTarget of(ChatTimeline.Entry entry) {
		return entry == null ? null : from(entry.raw, entry.id, entry);
	}

	public static ReplyTarget of(GuiMessage message) {
		return message == null ? null : from(message.content(), "", message);
	}

	private static ReplyTarget from(Component raw, String messageId, Object key) {
		String insertion = raw.getStyle().getInsertion();
		if (insertion != null && insertion.startsWith(PRIVATE)) {
			DirectMessages.Message dm;
			try {
				dm = DirectMessages.message(Long.parseLong(insertion.substring(PRIVATE.length())));
			} catch (NumberFormatException e) {
				return null;
			}
			if (dm == null) {
				return null; // fell out of the cache: nobody to answer to
			}
			DirectMessages.Partner partner = DirectMessages.partnerOf(dm);
			return new ReplyTarget(partner.name(), dm.body(), "", partner, key);
		}
		String line = raw.getString().trim();
		String author = ChatReply.authorOf(line);
		if (author == null) {
			return null; // system lines ("X joined the game") have nobody to answer
		}
		return new ReplyTarget(author, ChatReply.bodyOf(line), messageId == null ? "" : messageId, null, key);
	}
}
