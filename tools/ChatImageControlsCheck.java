import net.minecraft.client.GuiMessage;
import xyz.w4ve.wavemotes.client.media.ChatImageControls;
import xyz.w4ve.wavemotes.client.media.ChatMedia;

import java.util.ArrayList;
import java.util.List;

/** Checks that resizing/hiding an image compacts its current lines. */
public class ChatImageControlsCheck {
	private static int fails;

	private static void check(String label, Object actual, Object expected) {
		boolean ok = String.valueOf(actual).equals(String.valueOf(expected));
		if (!ok) fails++;
		System.out.println((ok ? "  OK    " : "  FALLA ") + label + ": " + actual
				+ (ok ? "" : " (esperaba " + expected + ")"));
	}

	private static List<GuiMessage.Line> image(int size, int lineHeight) {
		int count = (size + lineHeight - 1) / lineHeight;
		List<GuiMessage.Line> lines = new ArrayList<>();
		for (int line = count - 1; line >= 0; line--) {
			lines.add(new GuiMessage.Line(42,
					ChatMedia.markerLine("photo.png", size, size, line, count), null, false));
		}
		return lines;
	}

	public static void main(String[] args) {
		List<GuiMessage.Line> lines = image(36, 9);
		check("lineas iniciales", lines.size(), 4);
		check("se puede achicar", ChatImageControls.resize(lines, 0, 0.5, 9), true);
		check("achicar compacta lineas", lines.size(), 2);
		ChatMedia.Marker marker = ChatMedia.markerOf(lines.get(0).content());
		check("nuevo ancho", marker.width(), 18);
		check("nuevo alto", marker.height(), 18);
		check("quitar funciona", ChatImageControls.hide(lines, 0, 9), true);
		check("quitar no deja huecos", lines.size(), 0);
		System.out.println(fails == 0 ? "\nTODO OK" : "\n" + fails + " FALLARON");
		System.exit(fails == 0 ? 0 : 1);
	}
}
