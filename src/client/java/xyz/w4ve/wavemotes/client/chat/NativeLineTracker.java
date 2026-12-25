package xyz.w4ve.wavemotes.client.chat;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.GuiMessage;

/**
 * Ordinary chat lines of this server, waiting to learn which hub message they are.
 *
 * <p>The server says "the last line from this sender is #seq" right after
 * sending it, on the same connection, so the line is the one that arrived
 * from that sender since its previous mark: exact by order, never by text. A
 * line the player did not get (hidden chat, chat delay) leaves nothing
 * pending, and its mark is ignored. Client thread only.
 */
public final class NativeLineTracker {
    private NativeLineTracker() {}
    private static final Map<UUID, GuiMessage> unmarked = new HashMap<>();
    private static final Map<String, GuiMessage> marked = new LinkedHashMap<>(64, .75f, false) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, GuiMessage> eldest) { return size() > 256; }
    };

    public static void shown(UUID sender, GuiMessage line) { unmarked.put(sender, line); }

    public static void mark(UUID sender, long seq) {
        GuiMessage line = unmarked.remove(sender);
        if (line != null) marked.put(sender + ":" + seq, line);
    }

    public static GuiMessage take(UUID sender, long seq) { return marked.remove(sender + ":" + seq); }

    public static void clear() { unmarked.clear(); marked.clear(); }
}
