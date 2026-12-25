package xyz.w4ve.wavemotes.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import xyz.w4ve.wavemotes.client.dm.DirectMessagesScreen;
import xyz.w4ve.wavemotes.client.music.JamsScreen;
import xyz.w4ve.wavemotes.client.music.MusicScreen;

import java.util.function.Consumer;

/**
 * The row of tabs at the top of our screens.
 *
 * <p>Messages, music and jams were three separate screens reached three separate
 * ways, and one of them only from a command. They are one thing to the person
 * using them, so they get one row: wherever you are, the others are one click
 * away and you can see they exist at all.
 *
 * <p>The current tab is the one that cannot be pressed, which is how a tab bar
 * has always said "you are here" without needing a word for it.
 */
public final class WaveChatTabs {
	private WaveChatTabs() {}

	public enum Tab { MESSAGES, MUSIC, JAMS }

	/** Height of the bar, so screens know where their own content starts. */
	public static final int HEIGHT = 20;
	public static final int TOP = 4;
	private static final int GAP = 3;

	/**
	 * Adds the tabs to a screen.
	 *
	 * @param screen  the screen they are drawn on, for its width and font
	 * @param current which one is this screen
	 * @param parent  where Escape goes, carried across so a tab does not lose it
	 * @param add     the screen's own {@code addRenderableWidget}
	 */
	public static void add(Screen screen, Tab current, Screen parent,
			Consumer<AbstractWidget> add) {
		Minecraft mc = Minecraft.getInstance();
		Tab[] tabs = Tab.values();
		int[] widths = new int[tabs.length];
		int total = 0;
		for (int i = 0; i < tabs.length; i++) {
			widths[i] = Math.max(60, mc.font.width(label(tabs[i])) + 18);
			total += widths[i];
		}
		total += GAP * (tabs.length - 1);
		int x = screen.width / 2 - total / 2;
		for (int i = 0; i < tabs.length; i++) {
			Tab tab = tabs[i];
			Button button = Button.builder(label(tab), b -> open(tab, parent))
					.bounds(x, TOP, widths[i], HEIGHT)
					.tooltip(net.minecraft.client.gui.components.Tooltip.create(
							tab != Tab.MUSIC && !inGame()
									? Component.translatable("wavechat.tab.needs_world")
									: hint(tab)))
					.build();
			// The tab you are on is not a place you can go to. Nor is one that
			// needs a server when there is no server: messages and jams are about
			// other people, and out at the title screen there are none.
			button.active = tab != current && (tab == Tab.MUSIC || inGame());
			add.accept(button);
			x += widths[i] + GAP;
		}
	}

	/** True when there is a world, and so somebody to talk to. */
	private static boolean inGame() {
		return Minecraft.getInstance().player != null;
	}

	private static void open(Tab tab, Screen parent) {
		Minecraft mc = Minecraft.getInstance();
		mc.setScreen(switch (tab) {
			case MESSAGES -> new DirectMessagesScreen(parent);
			case MUSIC -> new MusicScreen(parent);
			case JAMS -> new JamsScreen(parent);
		});
	}

	private static Component label(Tab tab) {
		return Component.translatable(switch (tab) {
			case MESSAGES -> "wavechat.tab.messages";
			case MUSIC -> "wavechat.tab.music";
			case JAMS -> "wavechat.tab.jams";
		});
	}

	private static Component hint(Tab tab) {
		return Component.translatable(switch (tab) {
			case MESSAGES -> "wavechat.tab.messages_hint";
			case MUSIC -> "wavechat.tab.music_hint";
			case JAMS -> "wavechat.tab.jams_hint";
		});
	}
}
