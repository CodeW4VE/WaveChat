package xyz.w4ve.wavemotes.client.chat;

import com.google.gson.JsonObject;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One bounded, authorized channel page. Kept separate from the live HUD. */
public final class NativeHistory {
    private final NativeTimeline decoder;
    private String channel = "", generation = "";
    private Map<String,NativeTimeline.Message> messages = Map.of();
    private boolean more;
    public NativeHistory(String community) { decoder = new NativeTimeline(community); }
    public synchronized void clear() { channel = generation = ""; messages = Map.of(); more = false; }
    public synchronized boolean active(String selected) { return !channel.isEmpty() && channel.equals(selected); }
    public synchronized boolean more(String selected) { return active(selected) && more; }
    public synchronized List<NativeTimeline.Message> messages(String selected) { return active(selected) ? List.copyOf(messages.values()) : List.of(); }
    public synchronized NativeTimeline.Message message(String id) { return messages.get(id); }
    public synchronized void page(JsonObject payload, String expectedChannel, long before, String expectedGeneration, long minimumCursor) {
        if (!expectedGeneration.equals(payload.get("generation").getAsString())
                || !expectedChannel.equals(payload.get("channel").getAsString())
                || number(payload, "before") != before || number(payload, "cursor") < minimumCursor)
            throw new IllegalArgumentException("history page is outside the current view");
        var values = payload.getAsJsonArray("messages");
        if (values == null || values.size() > 50 || !payload.get("more").isJsonPrimitive()
                || !payload.get("more").getAsJsonPrimitive().isBoolean()) throw new IllegalArgumentException("invalid history page");
        var next = new LinkedHashMap<String,NativeTimeline.Message>(); long sequence = 0;
        for (var item : values) {
            var message = decoder.decodeMessage(item.getAsJsonObject());
            if (!message.channel().equals(expectedChannel) || message.sequence() <= sequence
                    || (before > 0 && message.sequence() >= before) || next.put(message.id(), message) != null)
                throw new IllegalArgumentException("invalid history ordering");
            sequence = message.sequence();
        }
        long nextBefore = number(payload, "next_before");
        if (nextBefore != (next.isEmpty() ? 0 : next.values().iterator().next().sequence())
                || (next.isEmpty() && payload.get("more").getAsBoolean()))
            throw new IllegalArgumentException("invalid history continuation");
        channel = expectedChannel; generation = expectedGeneration; messages = next; more = payload.get("more").getAsBoolean();
    }
    public synchronized void feed(JsonObject payload) {
        if (channel.isEmpty()) return;
        if (payload.get("reset").getAsBoolean() || !generation.equals(payload.get("generation").getAsString())) { clear(); return; }
        var next = new LinkedHashMap<>(messages);
        for (var item : payload.getAsJsonArray("events")) {
            var event = item.getAsJsonObject();
            String id = event.get("message").getAsString();
            var previous = next.get(id);
            if (previous == null) continue;
            var updated = decoder.decodeMessage(event.getAsJsonObject("payload"));
            if (!updated.id().equals(id) || !updated.channel().equals(channel)) throw new IllegalArgumentException("history event identity mismatch");
            if (updated.revision() == previous.revision() && !updated.canonical().equals(previous.canonical()))
                throw new IllegalArgumentException("conflicting history revision");
            if (updated.revision() >= previous.revision()) next.put(id, updated);
        }
        messages = next;
    }
    private static long number(JsonObject object, String field) {
        var value = object.get(field);
        if (value == null || !value.toString().matches("[0-9]{1,16}")) throw new IllegalArgumentException("invalid history number");
        long number = value.getAsLong();
        if (number < 0 || number > 9_007_199_254_740_991L) throw new IllegalArgumentException("invalid history number");
        return number;
    }
}
