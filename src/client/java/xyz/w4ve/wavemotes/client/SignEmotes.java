package xyz.w4ve.wavemotes.client;

import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.util.FormattedCharSequence;

/**
 * Emote glyphs drawn in white on signs, so they keep their own colours.
 *
 * <p>Minecraft multiplies every glyph by the text colour, and sign text is black
 * unless it is dyed: an emote came out as a black silhouette. White leaves the
 * picture untouched. Used by the placed sign (SignTextMixin) and by the edit
 * screen's preview (SignEditScreenMixin), so both look the same.
 *
 * <p>Only on servers where WaveChat is active: elsewhere a Private Use Area
 * glyph may be a server's own icon, tinted on purpose.
 */
public final class SignEmotes {
	private SignEmotes() {}

	private static final TextColor WHITE = TextColor.fromRgb(0xFFFFFF);

	public static boolean active() {
		return WaveChatScope.active();
	}

	public static FormattedCharSequence colour(FormattedCharSequence line) {
		if (line == null) {
			return null;
		}
		return sink -> line.accept((index, style, codepoint) ->
				sink.accept(index, Character.getType(codepoint) == Character.PRIVATE_USE
						? style.withColor(WHITE) : style, codepoint));
	}

	public static FormattedCharSequence colour(String line) {
		return colour(FormattedCharSequence.forward(line, Style.EMPTY));
	}
}
