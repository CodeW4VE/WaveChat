package xyz.w4ve.wavemotes.client.music;

import com.mojang.blaze3d.systems.RenderSystem;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import com.mojang.math.Axis;

import xyz.w4ve.wavemotes.client.WaveMotesConfig;

import java.util.List;

/**
 * The record in the corner: what is playing, and how far in.
 *
 * <p>A vanilla music disc as the body and the album cover cut into a circle
 * spinning where the label goes. The point of doing it this way is that it reads
 * as part of Minecraft instead of a square picture stuck on the screen, and you
 * still know at a glance what is on.
 *
 * <p>The disc is <b>not</b> random: it comes from the track id, so a song always
 * gets the same record. Random would be noise; stable turns into a small joke
 * people notice by the third time they hear the same song.
 *
 * <p>If there is no cover, or it could not be read, the vanilla disc is left
 * alone with its own label and nothing looks broken.
 */
public final class MusicHud {
	private MusicHud() {}

	/** Every disc in the game. Order matters: it is what the id indexes into. */
	private static final List<Item> DISCS = List.of(
			Items.MUSIC_DISC_13, Items.MUSIC_DISC_CAT, Items.MUSIC_DISC_BLOCKS,
			Items.MUSIC_DISC_CHIRP, Items.MUSIC_DISC_FAR, Items.MUSIC_DISC_MALL,
			Items.MUSIC_DISC_MELLOHI, Items.MUSIC_DISC_STAL, Items.MUSIC_DISC_STRAD,
			Items.MUSIC_DISC_WARD, Items.MUSIC_DISC_11, Items.MUSIC_DISC_WAIT,
			Items.MUSIC_DISC_OTHERSIDE, Items.MUSIC_DISC_5, Items.MUSIC_DISC_PIGSTEP,
			Items.MUSIC_DISC_RELIC, Items.MUSIC_DISC_CREATOR, Items.MUSIC_DISC_PRECIPICE);

	private static final int MARGIN = 6;
	/** Drawn size of the record. The vanilla sprite is 16, so this scales it. */
	private static final int DISC = 34;
	/** The cover sits where the label is: a bit over a third of the record. */
	private static final float LABEL_FRACTION = 0.42F;
	/** A turn every six seconds. Slow enough not to pull the eye. */
	private static final double TURN_SECONDS = 6.0;
	private static final int TEXT_WIDTH = 150;

	public static void render(GuiGraphics graphics) {
		Minecraft mc = Minecraft.getInstance();
		if (mc == null || mc.options.hideGui || mc.player == null) {
			return;
		}
		if (!MusicPlayer.isPlaying() || !WaveMotesConfig.get().musicHudEnabled) {
			return;
		}
		render(graphics, originX(mc), originY(mc), alpha());
	}

	/** Total width of the widget, so it can be dragged without leaving the screen. */
	public static int width() {
		return DISC + 6 + TEXT_WIDTH;
	}

	public static int height() {
		return DISC;
	}

	/** Top-left corner, from the fraction stored in the settings. */
	public static int originX(Minecraft mc) {
		double fraction = WaveMotesConfig.get().musicHudX;
		int max = Math.max(0, mc.getWindow().getGuiScaledWidth() - width());
		// No margin added on top: the drag turns a position into this same fraction,
		// and adding anything here would make the widget sit where it was not dropped.
		return Math.max(0, Math.min(max, (int) Math.round(fraction * max)));
	}

	public static int originY(Minecraft mc) {
		double fraction = WaveMotesConfig.get().musicHudY;
		int max = Math.max(0, mc.getWindow().getGuiScaledHeight() - height());
		return Math.max(0, Math.min(max, (int) Math.round(fraction * max)));
	}

	private static float alpha() {
		return Math.max(0.2F, Math.min(1.0F, WaveMotesConfig.get().musicHudOpacity / 100.0F));
	}

	/** Drawn at a given place, which is what lets the placing screen preview it. */
	public static void render(GuiGraphics graphics, int x, int y, float alpha) {
		Minecraft mc = Minecraft.getInstance();
		Track track = MusicPlayer.track();
		if (track != null && track.hasArt()) {
			// Safe every frame: it only fires the download once, and it uploads what
			// already arrived here, where GL calls are allowed.
			AlbumArt.request(track.artUrl());
			AlbumArt.pump();
		}
		int shade = Math.round(alpha * 255) << 24;

		drawRecord(graphics, mc, track, x, y);

		Font font = mc.font;
		int textX = x + DISC + 6;
		int textY = y + 3;
		String title = track == null || track.title().isEmpty() ? "…" : track.title();
		title = scroll(font, title, TEXT_WIDTH);
		graphics.drawString(font, font.plainSubstrByWidth(title, TEXT_WIDTH), textX, textY,
				shade | 0xFFFFFF, true);
		if (track != null && !track.artist().isEmpty()) {
			graphics.drawString(font, font.plainSubstrByWidth(track.artist(), TEXT_WIDTH),
					textX, textY + 10, shade | 0xAAAAAA, true);
		}
		drawProgress(graphics, textX, y + DISC - 8, shade);
		JamPresence.draw(graphics, textX, y + DISC + 2, shade);
		JamActivity.draw(graphics, textX, y + DISC + (JamPresence.listeners().isEmpty() ? 2 : 12), shade);
	}

	/**
	 * A title too long to fit, sliding through the space there is.
	 *
	 * <p>Cutting it off looked like the song was called "Radiohead - Jigsaw
	 * Falling Int", and making the record wider would mean a name deciding how
	 * much of the screen it covers. Minecraft does this in its own lists, so it
	 * is the thing people already recognise.
	 *
	 * <p>It pauses at each end. A loop that never stops moving is unreadable and
	 * impossible to ignore, which for something meant to sit in the corner is
	 * the wrong kind of noticeable.
	 */
	private static String scroll(net.minecraft.client.gui.Font font, String text, int width) {
		if (font.width(text) <= width) {
			return text;
		}
		String padded = text + "   ";
		int steps = padded.length();
		// A step every four ticks: slow enough to read a word at a time.
		long tick = (System.currentTimeMillis() / 200) % (steps + PAUSE * 2);
		int start;
		if (tick < PAUSE) {
			start = 0;
		} else if (tick < PAUSE + steps) {
			start = (int) (tick - PAUSE);
		} else {
			// Held at the end for the same beat before starting over.
			start = steps - 1;
		}
		String rolled = padded.substring(Math.min(start, padded.length())) + padded;
		return rolled;
	}

	/** How long it waits at each end, in the same steps as the scroll. */
	private static final int PAUSE = 8;

	private static void drawRecord(GuiGraphics graphics, Minecraft mc, Track track, int x, int y) {
		float scale = DISC / 16.0F;
		graphics.pose().pushPose();
		graphics.pose().translate(x, y, 0.0F);
		graphics.pose().scale(scale, scale, 1.0F);
		graphics.renderItem(new ItemStack(discFor(track)), 0, 0);
		graphics.pose().popPose();

		ResourceLocation cover = coverTexture(track);
		if (cover == null) {
			return;
		}
		int label = Math.round(DISC * LABEL_FRACTION);
		double angle = (System.currentTimeMillis() % (long) (TURN_SECONDS * 1000))
				/ (TURN_SECONDS * 1000.0) * 360.0;
		graphics.pose().pushPose();
		// Turn around the middle of the record, not around the corner of the screen.
		graphics.pose().translate(x + DISC / 2.0F, y + DISC / 2.0F, 0.0F);
		graphics.pose().mulPose(Axis.ZP.rotationDegrees((float) angle));
		graphics.pose().translate(-label / 2.0F, -label / 2.0F, 0.0F);
		RenderSystem.enableBlend();
		// The overload with an explicit region, which is the one that SCALES: the
		// nine argument one matches source and destination and would draw the top
		// left corner of the cover at 1:1 (the bug kades found in the editor).
		AlbumArt.draw(graphics, cover, 0, 0, label, label);
		RenderSystem.disableBlend();
		graphics.pose().popPose();
	}

	private static void drawProgress(GuiGraphics graphics, int x, int y, int shade) {
		double length = MusicPlayer.length();
		String position = clock(MusicPlayer.position());
		Font font = Minecraft.getInstance().font;
		if (length <= 0.0) {
			graphics.drawString(font, position, x, y, shade | 0x888888, true);
			return;
		}
		int width = 100;
		int filled = Math.round(width * MusicPlayer.progress());
		graphics.fill(x, y + 2, x + width, y + 3, shade | 0x3A3A3A);
		graphics.fill(x, y + 2, x + filled, y + 3, shade | 0xFFFFFF);
		graphics.drawString(font, position + " / " + clock(length), x + width + 5, y - 1,
				shade | 0x888888, true);
	}

	/** The same song always gets the same record. */
	private static Item discFor(Track track) {
		String id = track == null ? "" : track.id();
		int index = Math.floorMod(id.hashCode(), DISCS.size());
		return DISCS.get(index);
	}

	private static ResourceLocation coverTexture(Track track) {
		if (track == null || !track.hasArt()) {
			return null;
		}
		return AlbumArt.get(track.artUrl());
	}

	private static String clock(double seconds) {
		int total = (int) Math.max(0, Math.round(seconds));
		return String.format("%d:%02d", total / 60, total % 60);
	}
}
