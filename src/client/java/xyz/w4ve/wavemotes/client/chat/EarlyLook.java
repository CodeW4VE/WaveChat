package xyz.w4ve.wavemotes.client.chat;

import net.minecraft.network.chat.Component;

import xyz.w4ve.wavemotes.client.EmojiFont;
import xyz.w4ve.wavemotes.client.WaveMotesConfig;
import xyz.w4ve.wavemotes.client.music.JamInvite;
import xyz.w4ve.wavemotes.client.reply.ChatLinks;
import xyz.w4ve.wavemotes.client.reply.ChatReply;
import xyz.w4ve.wavemotes.client.reply.ChatRich;
import xyz.w4ve.wavemotes.client.reply.RichTags;

/**
 * The look a chat line gets on arrival (ChatComponentMixin), for a reply drawn
 * before it arrives. Without it the early copy had no emoji font, so an emote in
 * the reply showed as a blank or a resource pack's icon until the real line came.
 * Images are left out: they are expanded when the real line lands.
 */
public final class EarlyLook {
	private EarlyLook() {}

	public static Component of(Component raw) {
		Component message = ChatRich.decorate(raw);
		message = JamInvite.decorate(message);
		if (WaveMotesConfig.get().richTagsEnabled) message = RichTags.decorate(message);
		message = ChatLinks.decorate(ChatReply.decorate(message));
		return EmojiFont.apply(message);
	}
}
