package xyz.w4ve.wavemotes.client.media;

import net.minecraft.client.GuiMessage;
import xyz.w4ve.wavemotes.client.WaveMotesConfig;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Local size/visibility changes applied to images already in chat. */
public final class ChatImageControls {
	private ChatImageControls() {}

	private record Key(int addedTime, String id) {}
	public record Size(int width, int height) {
		public boolean hidden() {
			return width <= 0 || height <= 0;
		}
	}
	private static final Map<Key, Size> OVERRIDES = new HashMap<>();
	private static final String HIDDEN = "hidden";

	public static boolean resize(List<GuiMessage.Line> lines, int clickedIndex,
			double factor, int lineHeight) {
		if (clickedIndex < 0 || clickedIndex >= lines.size()) return false;
		GuiMessage.Line clicked = lines.get(clickedIndex);
		ChatMedia.Marker marker = ChatMedia.markerOf(clicked.content());
		if (marker == null) return false;
		int width = Math.max(8, (int) Math.round(marker.width() * factor));
		int height = Math.max(Math.max(1, lineHeight),
				(int) Math.round(marker.height() * factor));
		Key key = new Key(clicked.addedTime(), marker.id());
		Size size = new Size(width, height);
		OVERRIDES.put(key, size);
		persist(marker.id(), width + "x" + height);
		apply(lines, key, size, lineHeight);
		return true;
	}

	public static boolean hide(List<GuiMessage.Line> lines, int clickedIndex, int lineHeight) {
		if (clickedIndex < 0 || clickedIndex >= lines.size()) return false;
		GuiMessage.Line clicked = lines.get(clickedIndex);
		ChatMedia.Marker marker = ChatMedia.markerOf(clicked.content());
		if (marker == null) return false;
		Key key = new Key(clicked.addedTime(), marker.id());
		Size hidden = new Size(0, 0);
		OVERRIDES.put(key, hidden);
		persist(marker.id(), HIDDEN);
		apply(lines, key, hidden, lineHeight);
		return true;
	}

	/** Persistent preference, also applied if the same image shows up again. */
	public static Size preferredSize(String id, int defaultWidth, int defaultHeight) {
		String raw;
		try {
			raw = WaveMotesConfig.get().mediaImageOverrides.get(id);
		} catch (Throwable noGameEnvironment) {
			// Harnesses without Fabric have no config folder; in game it is already loaded.
			return new Size(defaultWidth, defaultHeight);
		}
		if (HIDDEN.equals(raw)) return new Size(0, 0);
		if (raw != null) {
			int split = raw.indexOf('x');
			try {
				int width = Integer.parseInt(raw.substring(0, split));
				int height = Integer.parseInt(raw.substring(split + 1));
				if (width > 0 && height > 0) return new Size(width, height);
			} catch (RuntimeException ignored) {
				// One corrupt manual entry must not stop the image from showing.
			}
		}
		return new Size(defaultWidth, defaultHeight);
	}

	/** Clears every choice and lets chat rebuild its base sizes. */
	public static int resetAll() {
		WaveMotesConfig cfg = WaveMotesConfig.get();
		int count = cfg.mediaImageOverrides.size();
		cfg.mediaImageOverrides.clear();
		cfg.save();
		OVERRIDES.clear();
		return count;
	}

	/** Vanilla rebuilds the lines when chat scale changes; this reapplies the choice. */
	public static void reapply(List<GuiMessage.Line> lines, int lineHeight) {
		for (Map.Entry<Key, Size> entry : List.copyOf(OVERRIDES.entrySet())) {
			apply(lines, entry.getKey(), entry.getValue(), lineHeight);
		}
	}

	private static void apply(List<GuiMessage.Line> lines, Key key, Size size, int lineHeight) {
		List<Integer> found = new ArrayList<>();
		GuiMessage.Line template = null;
		for (int i = 0; i < lines.size(); i++) {
			GuiMessage.Line line = lines.get(i);
			if (line.addedTime() != key.addedTime()) continue;
			ChatMedia.Marker marker = ChatMedia.markerOf(line.content());
			if (marker != null && marker.id().equals(key.id())) {
				found.add(i);
				if (template == null) template = line;
			}
		}
		if (found.isEmpty() || template == null) return;
		ChatMedia.Marker shape = ChatMedia.markerOf(template.content());
		boolean spoiler = shape != null && shape.spoiler();
		int insertAt = found.get(0);
		boolean endOfEntry = found.stream().anyMatch(i -> lines.get(i).endOfEntry());
		for (int i = found.size() - 1; i >= 0; i--) {
			lines.remove((int) found.get(i));
		}
		if (size.width() <= 0 || size.height() <= 0) return;

		int count = Math.max(1, (size.height() + Math.max(1, lineHeight) - 1)
				/ Math.max(1, lineHeight));
		List<GuiMessage.Line> replacement = new ArrayList<>(count);
		// trimmedMessages stores the lines in reverse order (bottom to top).
		for (int line = count - 1; line >= 0; line--) {
			replacement.add(new GuiMessage.Line(key.addedTime(),
					ChatMedia.markerLine(key.id(), size.width(), size.height(), line, count, spoiler),
					template.tag(), endOfEntry && line == count - 1));
		}
		lines.addAll(insertAt, replacement);
	}

	private static void persist(String id, String value) {
		try {
			WaveMotesConfig cfg = WaveMotesConfig.get();
			cfg.mediaImageOverrides.put(id, value);
			cfg.save();
		} catch (Throwable ignored) {
			// Only happens in unit checks running without Fabric Loader.
		}
	}
}
