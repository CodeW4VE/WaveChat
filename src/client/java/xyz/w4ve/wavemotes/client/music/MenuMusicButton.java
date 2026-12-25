package xyz.w4ve.wavemotes.client.music;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.network.chat.Component;

/**
 * A way to the music from outside a world.
 *
 * <p>Leaving a server does not stop the music, and that is on purpose: it is a
 * music player, and stopping the record because you went to the server list
 * would be the wrong half of the choice. What was actually missing is the other
 * half, a way to reach it from out here, since the record in the corner is only
 * drawn while you are in a world.
 *
 * <p>A small square with a note on it, tucked into the corner rather than added
 * to the stack of menu buttons: it is ours, not Mojang's, and it should not
 * push their layout around or fight other mods for the same row.
 */
public final class MenuMusicButton {
	private MenuMusicButton() {}

	private static final int SIZE = 20;
	private static final int MARGIN = 4;
	private static final int GAP = 2;

	public static void register() {
		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
			if (!(screen instanceof TitleScreen) && !(screen instanceof JoinMultiplayerScreen)) {
				return;
			}
			Button button = Button.builder(Component.literal("♪"), b -> open(screen))
					.bounds(width - SIZE - MARGIN, MARGIN, SIZE, SIZE)
					.tooltip(net.minecraft.client.gui.components.Tooltip.create(
							Component.translatable("wavechat.music.menu_hint")))
					.build();
			Screens.getButtons(screen).add(button);
			dodge(screen, button, width);
			// Some mods add their buttons later than AFTER_INIT: look once more
			// on the first tick, when every mod has had its turn.
			boolean[] checked = {false};
			ScreenEvents.beforeTick(screen).register(s -> {
				if (!checked[0]) {
					checked[0] = true;
					dodge(s, button, width);
				}
			});
		});
	}

	/**
	 * The corner is not ours alone (ViaFabricPlus puts its button there too):
	 * while something covers the note, step to its left, and when the row runs
	 * out, go down a row under whatever was in the way.
	 */
	static void dodge(Screen screen, AbstractWidget ours, int width) {
		java.util.List<AbstractWidget> others = Screens.getButtons(screen);
		for (int guard = 0; guard < 64; guard++) {
			AbstractWidget hit = null;
			for (AbstractWidget w : others) {
				if (w != ours && w.visible && overlaps(ours, w)) {
					hit = w;
					break;
				}
			}
			if (hit == null) {
				return;
			}
			int x = hit.getX() - SIZE - GAP;
			if (x >= MARGIN) {
				ours.setX(x);
			} else {
				ours.setX(width - SIZE - MARGIN);
				ours.setY(hit.getY() + hit.getHeight() + GAP);
			}
		}
	}

	private static boolean overlaps(AbstractWidget a, AbstractWidget b) {
		return a.getX() < b.getX() + b.getWidth() && b.getX() < a.getX() + a.getWidth()
				&& a.getY() < b.getY() + b.getHeight() && b.getY() < a.getY() + a.getHeight();
	}

	private static void open(Screen from) {
		net.minecraft.client.Minecraft.getInstance().setScreen(new MusicScreen(from));
	}
}
