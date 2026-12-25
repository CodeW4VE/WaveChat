package xyz.w4ve.wavemotes.client;

import java.util.LinkedHashMap;
import java.util.Map;

/** Wire text stays readable to vanilla; PUA is a local rendering detail.
 * This class has no game dependency so transports can use the same rule.
 */
public final class CommunityEmoteCodec {
    private CommunityEmoteCodec() {}
    private static volatile Map<Integer, String> names = Map.of();
    public static void install(Map<String, Integer> entries) {
        Map<Integer, String> next = new LinkedHashMap<>();
        entries.forEach((name, cp) -> next.putIfAbsent(cp, ":" + name + ":"));
        names = Map.copyOf(next);
    }
    public static String readable(String text) {
        if (text == null || text.isEmpty()) return text;
        Map<Integer, String> snapshot = names;
        if (snapshot.isEmpty()) return text;
        StringBuilder out = new StringBuilder(text.length());
        text.codePoints().forEach(cp -> {
            String name = snapshot.get(cp);
            if (name == null) out.appendCodePoint(cp); else out.append(name);
        });
        return out.toString();
    }
}
