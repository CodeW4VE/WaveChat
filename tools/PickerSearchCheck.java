import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;
import xyz.w4ve.wavemotes.client.EmoteCatalog;
import xyz.w4ve.wavemotes.client.reply.EmotePicker;
import xyz.w4ve.wavemotes.client.reply.PickerTyping;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 5.0.4: the emote picker's search box (AmISalt, 13-dec-2026).
 *
 * <p>Runs inside Fabric's transformed classloader (launched by
 * {@code MixinIntegrationCheck <harness> PickerSearchCheck}), so the EditBox and
 * ChatScreen mixins are the real ones. What it holds down:
 * <ul>
 * <li>a letter typed with the picker open filters the picker and does NOT land
 *     in the chat box behind it (before 5.0.4 it did both);</li>
 * <li>the letter is the typed character, not the QWERTY key code;</li>
 * <li>with the picker closed the chat box types as always;</li>
 * <li>the box is drawn: the hint while empty, the text once typed, and the
 *     tabs keep their names;</li>
 * <li>a click on the search box picks nothing (a cast used to round it to row 0).</li>
 * </ul>
 */
public final class PickerSearchCheck {
	static int fails;

	static void check(String what, boolean ok) {
		if (!ok) fails++;
		System.out.println((ok ? "  OK    " : "  FALLA ") + what);
	}

	/** Also records the String overload, which the picker uses. */
	static final class Surface extends ChatRendererCheck.RecordingSurface {
		final List<String> strings = new ArrayList<>();
		Surface(Minecraft mc) { super(mc); }
		@Override public int drawString(Font font, String text, int x, int y, int color, boolean shadow) {
			strings.add(text);
			return x + font.width(text);
		}
		/** Emote cells: the fixture font cannot shape emote glyphs, and they are not what this checks. */
		@Override public int drawString(Font font, Component text, int x, int y, int color, boolean shadow) {
			return x + 8;
		}
		@Override public void flush() {}
	}

	static Field pickerField(Class<?> type) {
		for (Field f : type.getDeclaredFields()) {
			if (f.getType() == EmotePicker.class) {
				f.setAccessible(true);
				return f;
			}
		}
		throw new AssertionError("ChatScreen has no picker field: mixin not applied");
	}

	static Object field(Object owner, String name) throws Exception {
		Field f = owner.getClass().getDeclaredField(name);
		f.setAccessible(true);
		return f.get(owner);
	}

	public static void main(String[] args) throws Exception {
		ChatRendererCheck.main(new String[0]);
		Minecraft mc = Minecraft.getInstance();
		EmoteCatalog.load();
		EmoteCatalog.mergeDynamic(Map.of("zzsearchpog", 0xF0100, "zzsearchsob", 0xF0101));

		System.out.println("== buscador del picker");
		var screen = new ChatScreen("");
		ChatRendererCheck.set(mc, Minecraft.class, "screen", screen);
		ChatRendererCheck.set(screen, net.minecraft.client.gui.screens.Screen.class, "minecraft", mc);
		var input = new EditBox(mc.font, 0, 0, 200, 20, Component.literal("input"));
		input.setFocused(true);
		ChatRendererCheck.set(screen, ChatScreen.class, "input", input);
		check("ChatScreen implements PickerTyping (mixin applied)", screen instanceof PickerTyping);

		input.charTyped('a', 0);
		check("picker closed: the chat box types as always", input.getValue().equals("a"));
		input.setValue("half typed");

		Field pf = pickerField(ChatScreen.class);
		var picker = new EmotePicker(10, 10);
		pf.set(screen, picker);

		check("keyPressed of a letter is swallowed", screen.keyPressed(90, 0, 0));
		for (char c : "zzsearchp".toCharArray()) {
			input.charTyped(c, 0);
		}
		check("typed letters do not reach the chat box", input.getValue().equals("half typed"));
		check("they filter the picker", "zzsearchp".equals(field(picker, "filter")));
		@SuppressWarnings("unchecked")
		List<EmoteCatalog.Entry> shown = (List<EmoteCatalog.Entry>) field(picker, "shown");
		check("only the matching emote is left", shown.size() == 1 && shown.get(0).name().equals("zzsearchpog"));

		input.charTyped(' ', 0);
		input.charTyped('!', 0);
		check("other characters are swallowed too", input.getValue().equals("half typed")
				&& "zzsearchp".equals(field(picker, "filter")));

		// AZERTY: the key in Q's place types 'a'. The picker gets the character.
		var azerty = new EmotePicker(10, 10);
		pf.set(screen, azerty);
		screen.keyPressed(81, 16, 0); // GLFW_KEY_Q
		input.charTyped('a', 0);
		check("the typed character wins over the key code", "a".equals(field(azerty, "filter")));

		check("Backspace edits the filter", screen.keyPressed(259, 0, 0) && "".equals(field(azerty, "filter")));

		System.out.println("== dibujo");
		var empty = new EmotePicker(10, 10);
		var g = new Surface(mc);
		empty.render(g, mc.font, 0, 0);
		// No language is loaded here, so translatable text comes out as its key.
		check("hint shown while empty", g.strings.stream().anyMatch(s -> s.equals("wavechat.picker.search")));
		// (cut to the tab's width, the key is longer than "Emotes")
		check("the three tabs draw their own label", g.strings.stream()
				.filter(s -> s.startsWith("wavechat.") && !s.equals("wavechat.picker.search")).count() == 3);

		g = new Surface(mc);
		picker.render(g, mc.font, 0, 0);
		check("typed text shown in the box", g.strings.stream().anyMatch(s -> s.equals("zzsearchp")));
		check("and the hint is gone", g.strings.stream().noneMatch(s -> s.equals("wavechat.picker.search")));
		check("no ':filter' in the tabs any more", g.strings.stream().noneMatch(s -> s.startsWith(":zz")));

		// The search box is the 12 px row under the 13 px tabs: y+14..y+26.
		check("a click on the search box picks nothing", empty.clicked(10 + 10, 10 + 20) == null);
		check("a click on the first cell still picks it", empty.clicked(10 + 4 + 8, 10 + 26 + 8) != null);

		pf.set(screen, null);
		System.out.println(fails == 0 ? "PASS PickerSearchCheck" : "FAIL PickerSearchCheck: " + fails);
		if (fails > 0) throw new AssertionError(fails + " checks failed");
	}
}
