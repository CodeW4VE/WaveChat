package xyz.w4ve.wavemotes.server;

import java.util.regex.Pattern;

/**
 * Spoilers, for a player whose chat cannot cover them (no WaveChat).
 *
 * <p>The hub sends a community's lines with their spoilers intact: the text
 * keeps its {@code ||bars||} and a spoiler picture travels as
 * {@code [spoil:...]}, so WaveChat can draw both covered until clicked, like
 * Discord. Plain Minecraft would print the text in the open, so here both
 * become {@code [spoiler]}, which is all the hub used to send anybody.
 */
public final class PlainSpoilers {
    private PlainSpoilers() {}

    private static final Pattern TEXT = Pattern.compile("\\|\\|(.+?)\\|\\|", Pattern.DOTALL);
    private static final Pattern PICTURE =
            Pattern.compile("\\[spoil:[A-Za-z0-9][A-Za-z0-9_.-]{0,63}:\\d{1,5}x\\d{1,5}\\]");

    public static String hide(String body) {
        if (body == null || (body.indexOf("||") < 0 && body.indexOf("[spoil:") < 0)) {
            return body;
        }
        return PICTURE.matcher(TEXT.matcher(body).replaceAll("[spoiler]")).replaceAll("[spoiler]");
    }
}
