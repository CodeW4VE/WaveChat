package xyz.w4ve.wavemotes.client.reply;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;

import xyz.w4ve.wavemotes.client.DiscordMentions;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tags you type in chat that fill themselves in on send (WaveChat F5).
 *
 * <ul>
 * <li>{@code <item>}: what you are holding.</li>
 * <li>{@code <entity>}: what you are looking at.</li>
 * <li>{@code <player:Nick>}: a mention of somebody.</li>
 * </ul>
 *
 * <p><b>They are filled in on send, not at draw time</b>, and that is the
 * decision everything else follows from. The message goes out as plain text
 * ({@code [Diamond Pickaxe]}, {@code @Hugo}), so people without the mod
 * understand it, it reads well in Discord and it reaches the other servers just
 * the same. If they were filled in at draw time, everyone would see something
 * different: your hand, not the hand of whoever spoke.
 *
 * <p>All the mod does on receiving is paint it better: the mention in colour,
 * and a sound if the mention is you. Without the mod it still reads perfectly.
 */
public final class RichTags {
	private RichTags() {}

	private static final Pattern PLAYER = Pattern.compile("<player:([A-Za-z0-9_]{1,16})>");
	/** Already expanded mentions, to paint them on receive. */
	private static final Pattern MENTION = Pattern.compile("@([A-Za-z0-9_.]{1,32})");

	private static final int MENTION_COLOR = 0x55FFFF;
	private static final int SELF_COLOR = 0xFFD700;

	/** Fills in the tags of a message about to be sent. */
	public static String expand(String message) {
		if (message == null || message.indexOf('<') < 0) {
			return message;
		}
		String out = message;
		if (out.contains("<item>")) {
			out = out.replace("<item>", "[" + heldName() + "]");
		}
		if (out.contains("<entity>")) {
			out = out.replace("<entity>", "[" + lookedAtName() + "]");
		}
		Matcher m = PLAYER.matcher(out);
		if (m.find()) {
			out = m.replaceAll("@$1");
		}
		return out;
	}

	private static String heldName() {
		LocalPlayer p = Minecraft.getInstance().player;
		if (p == null) {
			return "nothing";
		}
		ItemStack stack = p.getMainHandItem();
		if (stack.isEmpty()) {
			stack = p.getOffhandItem();
		}
		if (stack.isEmpty()) {
			return "empty hand";
		}
		String name = stack.getHoverName().getString();
		return stack.getCount() > 1 ? stack.getCount() + "x " + name : name;
	}

	private static String lookedAtName() {
		Minecraft mc = Minecraft.getInstance();
		Entity target = mc.crosshairPickEntity;
		if (target != null) {
			return target.getDisplayName().getString();
		}
		if (mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult hit && mc.level != null) {
			var state = mc.level.getBlockState(hit.getBlockPos());
			if (!state.isAir()) {
				return state.getBlock().getName().getString();
			}
		}
		return "nothing";
	}

	/**
	 * Paints the mentions of a received message. Returns the same component if
	 * there is none, so nothing is rebuilt for fun: this runs for every line
	 * coming into chat.
	 */
	public static Component decorate(Component in) {
		String flat = in.getString();
		if (flat.indexOf('@') < 0 || !MENTION.matcher(flat).find()) {
			return in;
		}
		String self = selfName();
		MutableComponent out = Component.empty();
		boolean[] touched = {false};
		in.visit((style, text) -> {
			Matcher m = MENTION.matcher(text);
			int last = 0;
			while (m.find()) {
				if (m.start() > last) {
					out.append(Component.literal(text.substring(last, m.start())).withStyle(style));
				}
				DiscordMentions.Target target = DiscordMentions.targetOf(m.group(1));
				boolean isSelf = (self != null && m.group(1).equalsIgnoreCase(self))
						|| target == DiscordMentions.Target.SELF;
				if (!isSelf && target == DiscordMentions.Target.UNKNOWN) {
					out.append(Component.literal(m.group(0)).withStyle(style));
					last = m.end();
					continue;
				}
				Style mentionStyle = style.withColor(isSelf ? SELF_COLOR : MENTION_COLOR);
				if (isSelf) {
					mentionStyle = mentionStyle.withBold(true);
				}
				out.append(Component.literal(m.group(0)).withStyle(mentionStyle));
				touched[0] = true;
				last = m.end();
			}
			if (last < text.length()) {
				out.append(Component.literal(text.substring(last)).withStyle(style));
			}
			return Optional.empty();
		}, Style.EMPTY);
		return touched[0] ? out : in;
	}

	/** True if the message mentions you (for the sound). */
	public static boolean mentionsSelf(Component in) {
		String self = selfName();
		if (self == null) {
			return false;
		}
		Matcher m = MENTION.matcher(in.getString());
		while (m.find()) {
			if (m.group(1).equalsIgnoreCase(self)
					|| DiscordMentions.targetOf(m.group(1)) == DiscordMentions.Target.SELF) {
				return true;
			}
		}
		return false;
	}

	/** Null if there is no game yet: this runs for every incoming line. */
	private static String selfName() {
		try {
			LocalPlayer p = Minecraft.getInstance().player;
			return p == null ? null : p.getGameProfile().getName();
		} catch (Throwable e) {
			return null;
		}
	}

}
