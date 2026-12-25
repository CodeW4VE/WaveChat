package xyz.w4ve.wavemotes.client.music;

import com.google.gson.JsonObject;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import xyz.w4ve.wavemotes.client.WaveMotesConfig;

/**
 * "Sandwich moved to 1:20", "TVTvirus put on Jigsaw": a line that comes and goes
 * under the music widget when somebody else in the jam changes what everybody
 * hears. Without it a jam just jumped, and nobody knew whether it was a glitch or
 * a person.
 *
 * <p>The server keeps the last change with the room ({@code did}, keyed by the
 * room's turn), so it arrives with every beat until the next one: it is shown
 * once, never to whoever did it, and nothing from before you joined is replayed.
 */
public final class JamActivity {
	private JamActivity() {}

	static final long SHOW_MILLIS = 4500;
	static final long FADE_MILLIS = 600;

	private static String room = "";
	private static int lastSeq = -1;
	private static volatile Component line;
	private static volatile long shownAt;

	/** Game thread, with every beat's answer. */
	public static void offer(String inRoom, JsonObject did) {
		String me = Minecraft.getInstance().getUser().getName();
		Component said = take(inRoom, did, me);
		if (said == null) return;
		line = said;
		shownAt = System.currentTimeMillis();
		if (!MusicPlayer.isPlaying() || !WaveMotesConfig.get().musicHudEnabled) {
			// No widget to sit under: the action bar is where the game says such things.
			Minecraft.getInstance().gui.setOverlayMessage(said, false);
		}
	}

	/** What to say about this change, or null if it is not news for {@code me}. */
	public static synchronized Component take(String inRoom, JsonObject did, String me) {
		if (did == null || !did.has("seq") || !did.has("who") || !did.has("what")) return null;
		int seq = did.get("seq").getAsInt();
		if (!inRoom.equals(room)) {
			// Just joined (or moved): whatever happened before is not news.
			room = inRoom;
			lastSeq = seq;
			return null;
		}
		if (seq <= lastSeq) return null;
		lastSeq = seq;
		String who = did.get("who").getAsString();
		if (who.isEmpty() || who.equalsIgnoreCase(me)) return null;
		String what = did.get("what").getAsString();
		if (!what.matches("track|seek|pause|resume")) return null;
		String title = did.has("title") ? did.get("title").getAsString() : "";
		double at = did.has("at") ? did.get("at").getAsDouble() : 0;
		return Component.translatable("wavechat.jam.did." + what, who, title, clock(at));
	}

	static String clock(double seconds) {
		int total = (int) Math.max(0, Math.round(seconds));
		return total / 60 + ":" + String.format("%02d", total % 60);
	}

	/** Under the music widget, fading out. */
	public static void draw(GuiGraphics graphics, int x, int y, int shade) {
		Component said = line;
		if (said == null) return;
		long age = System.currentTimeMillis() - shownAt;
		if (age > SHOW_MILLIS) {
			line = null;
			return;
		}
		float fade = age < SHOW_MILLIS - FADE_MILLIS ? 1F : (SHOW_MILLIS - age) / (float) FADE_MILLIS;
		int alpha = Math.max(8, Math.round(((shade >>> 24) & 0xFF) * fade));
		Minecraft mc = Minecraft.getInstance();
		graphics.drawString(mc.font, said, x, y, (alpha << 24) | 0xD8C890, true);
	}

	/** For the checks: forget the room, as on leaving a server. */
	public static synchronized void reset() {
		room = "";
		lastSeq = -1;
		line = null;
	}
}
