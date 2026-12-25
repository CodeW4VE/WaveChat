import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import xyz.w4ve.wavemotes.client.media.ChatMedia;

import java.util.ArrayList;
import java.util.List;

/**
 * 5.0.4: video previews (PyraLeft, 13-dec-2026).
 *
 * <p>The bridge cuts the first seconds of a video into {@code <hash>-v<secs>.gif}
 * and pastes the video's URL right before the token. Held down here: the id is
 * read as a video with its length, the URL is hidden like any other but kept
 * as the thing to open, a plain GIF is never taken for a video, and the badge
 * says "▶ 0:25". Runs inside Fabric's transformer (the badge needs the font):
 * {@code java PickerSearchLauncher <harness> VideoPreviewCheck}.
 */
public final class VideoPreviewCheck {
	static int fails;

	static void check(String what, Object got, Object expected) {
		boolean ok = String.valueOf(got).equals(String.valueOf(expected));
		if (!ok) fails++;
		System.out.println((ok ? "  OK    " : "  FALLA ") + what + ": " + got
				+ (ok ? "" : " (esperaba " + expected + ")"));
	}

	static final class Surface extends ChatRendererCheck.RecordingSurface {
		final List<String> strings = new ArrayList<>();
		final List<int[]> fills = new ArrayList<>();
		Surface(Minecraft mc) { super(mc); }
		@Override public int drawString(Font font, String text, int x, int y, int color, boolean shadow) {
			strings.add(text + "@" + Integer.toHexString(color >>> 24));
			return x + font.width(text);
		}
		@Override public void fill(int x0, int y0, int x1, int y1, int color) { fills.add(new int[]{x0, y0, x1, y1, color}); }
		@Override public void flush() {}
	}

	public static void main(String[] args) throws Exception {
		ChatRendererCheck.main(new String[0]);
		Minecraft mc = Minecraft.getInstance();

		System.out.println("== id de vista previa");
		check("video id", ChatMedia.videoSeconds("eaaaeb47cbce2d40-v25.gif"), 25);
		check("video of unknown length", ChatMedia.videoSeconds("eaaaeb47cbce2d40-v0.gif"), 0);
		check("a plain GIF is not a video", ChatMedia.videoSeconds("eaaaeb47cbce2d40.gif"), -1);
		check("a still frame of a video is one too", ChatMedia.videoSeconds("eaaaeb47cbce2d40-v0.png"), 0);
		check("a plain uploaded picture is not", ChatMedia.videoSeconds("eaaaeb47cbce2d40.png"), -1);
		check("clock", ChatMedia.clock(25) + " " + ChatMedia.clock(3725), "0:25 62:05");

		System.out.println("== el link del video");
		String url = "https://cdn.discordapp.com/attachments/1/2/clip.mov?ex=6b20&is=6b1f&hm=ab&";
		Component in = Component.literal("<pyra> btw check " + url + " [img:aaaa1111bbbb2222-v25.gif:480x270]");
		Component out = ChatMedia.expand(in, 320, 9, 100, 20);
		check("the URL is hidden in chat", out.getString().contains("cdn.discordapp.com"), false);
		check("the text before it stays", out.getString().startsWith("<pyra> btw check"), true);
		check("and kept as what the preview opens", ChatMedia.videoSource("aaaa1111bbbb2222-v25.gif"), url);

		ChatMedia.expand(Component.literal("<a> https://tenor.com/view/x [img:cccc3333dddd4444.gif:200x200]"), 320, 9, 100, 20);
		check("a GIF never gets a video link", ChatMedia.videoSource("cccc3333dddd4444.gif"), null);
		ChatMedia.expand(Component.literal("<a> [img:eeee5555ffff6666-v9.gif:200x200]"), 320, 9, 100, 20);
		check("a preview without its URL has nothing to open", ChatMedia.videoSource("eeee5555ffff6666-v9.gif"), null);

		System.out.println("== insignia");
		var badge = Class.forName("xyz.w4ve.wavemotes.client.media.ChatMediaRenderer")
				.getDeclaredMethod("drawVideoBadge", net.minecraft.client.gui.GuiGraphics.class,
						ChatMedia.Marker.class, int.class, int.class, int.class, float.class);
		badge.setAccessible(true);
		var g = new Surface(mc);
		badge.invoke(null, g, new ChatMedia.Marker("aaaa1111bbbb2222-v25.gif", 240, 135, 0, 15), 10, 50, 9, 1.0F);
		check("says play and the length", g.strings, "[▶ 0:25@ff]");
		check("on a dark box inside the slice", g.fills.size() == 1 && g.fills.get(0)[1] >= 50 && g.fills.get(0)[3] <= 59, true);

		g = new Surface(mc);
		badge.invoke(null, g, new ChatMedia.Marker("aaaa1111bbbb2222-v0.gif", 240, 135, 0, 15), 10, 50, 9, 1.0F);
		check("unknown length: just the play sign", g.strings, "[▶@ff]");

		g = new Surface(mc);
		badge.invoke(null, g, new ChatMedia.Marker("cccc3333dddd4444.gif", 240, 135, 0, 15), 10, 50, 9, 1.0F);
		check("a GIF gets no badge", g.strings.size() + g.fills.size(), 0);

		g = new Surface(mc);
		badge.invoke(null, g, new ChatMedia.Marker("aaaa1111bbbb2222-v25.gif", 240, 135, 0, 15), 10, 50, 9, 0.01F);
		check("a faded line does not light the badge up", g.strings.size(), 0);

		System.out.println(fails == 0 ? "PASS VideoPreviewCheck" : "FAIL VideoPreviewCheck: " + fails);
		if (fails > 0) throw new AssertionError(fails + " checks failed");
	}
}
