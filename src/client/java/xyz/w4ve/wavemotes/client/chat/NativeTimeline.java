package xyz.w4ve.wavemotes.client.chat;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import xyz.w4ve.wavemotes.server.NativeMessage;
import xyz.w4ve.wavemotes.server.NativeProvenance;

/** Connection-owned native history. Opaque IDs never bind by author or text. */
public final class NativeTimeline {
    public record Message(NativeMessage canonical, Set<String> ownReactions) {
        public Message { ownReactions = Set.copyOf(ownReactions); }
        public String id() { return canonical.id(); }
        public String community() { return canonical.community(); }
        public String channel() { return canonical.channel(); }
        public String subject() { return canonical.subject(); }
        public String name() { return canonical.name(); }
        public String origin() { return canonical.origin(); }
        public String body() { return canonical.body(); }
        public String replyTo() { return canonical.replyTo(); }
        public long sequence() { return canonical.sequence(); }
        public long createdMillis() { return canonical.createdMillis(); }
        public int revision() { return canonical.revision(); }
        public boolean deleted() { return canonical.deleted(); }
        public Map<String,Integer> reactions() { return canonical.reactions(); }
        public NativeProvenance provenance() { return canonical.provenance(); }
    }
    private final String community;
    private Map<String,Message> messages = new LinkedHashMap<>();
    private String generation = "";
    private long cursor;
    private static final int LIMIT = 100;
    public NativeTimeline(String community) { this.community = key(community); }
    public synchronized String generation() { return generation; }
    public synchronized long cursor() { return cursor; }
    public synchronized Message message(String id) { return messages.get(id); }
    public synchronized List<Message> messages(String channel) {
        return messages.values().stream().filter(m -> m.channel().equals(channel)).toList();
    }
    public synchronized void clear() { messages = new LinkedHashMap<>(); generation = ""; cursor = 0; }

    public synchronized void apply(JsonObject feed) {
        String nextGeneration = feed.get("generation").getAsString();
        if (nextGeneration.isEmpty() || nextGeneration.length() > 256) throw new IllegalArgumentException("invalid generation");
        long nextCursor = number(feed.get("cursor"));
        boolean reset = bool(feed.get("reset"));
        if (!reset && (!nextGeneration.equals(generation) || nextCursor < cursor))
            throw new IllegalArgumentException("native view requires reset");
        Map<String,Message> next = reset ? new LinkedHashMap<>() : new LinkedHashMap<>(messages);
        JsonArray snapshot = feed.getAsJsonArray("messages"), events = feed.getAsJsonArray("events");
        if (snapshot.size() > LIMIT || events.size() > LIMIT || (reset && !events.isEmpty()) || (!reset && !snapshot.isEmpty()))
            throw new IllegalArgumentException("invalid native feed shape");
        for (JsonElement item : snapshot) {
            Message message = parse(item.getAsJsonObject());
            if (next.put(message.id(), message) != null) throw new IllegalArgumentException("duplicate native message");
        }
        long at = cursor;
        for (JsonElement item : events) {
            JsonObject event = item.getAsJsonObject();
            long eventCursor = number(event.get("cursor"));
            if (eventCursor <= at || eventCursor > nextCursor) throw new IllegalArgumentException("invalid event ordering");
            at = eventCursor;
            if (!Set.of("created", "edited", "reaction", "deleted").contains(event.get("kind").getAsString()))
                throw new IllegalArgumentException("unknown native event");
            Message message = parse(event.getAsJsonObject("payload"));
            if (!message.id().equals(event.get("message").getAsString()) || !message.channel().equals(event.get("channel").getAsString()))
                throw new IllegalArgumentException("event identity mismatch");
            Message old = next.get(message.id());
            if (old != null && old.revision() == message.revision() && !old.canonical().equals(message.canonical()))
                throw new IllegalArgumentException("conflicting native revision");
            if (old == null || old.revision() <= message.revision()) next.put(message.id(), message);
        }
        List<Message> ordered = new ArrayList<>(next.values());
        ordered.sort(Comparator.comparingLong(Message::sequence));
        Set<Long> sequences = new TreeSet<>();
        for (Message message : ordered) if (!sequences.add(message.sequence())) throw new IllegalArgumentException("duplicate sequence");
        Map<String,Message> bounded = new LinkedHashMap<>();
        for (Message message : ordered.subList(Math.max(0, ordered.size() - LIMIT), ordered.size())) bounded.put(message.id(), message);
        // Publish only after the entire feed validated, including revoked-view resets.
        messages = bounded; generation = nextGeneration; cursor = nextCursor;
    }

    private Message parse(JsonObject value) {
        NativeMessage canonical = NativeMessage.parse(value);
        if (!community.equals(canonical.community())) throw new IllegalArgumentException("wrong native community");
        JsonElement ownValue = value.get("own_reactions");
        if (ownValue == null || !ownValue.isJsonArray() || ownValue.getAsJsonArray().size() > 12)
            throw new IllegalArgumentException("invalid own reactions");
        Set<String> own = new TreeSet<>();
        for (JsonElement item : ownValue.getAsJsonArray()) {
            if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString())
                throw new IllegalArgumentException("invalid own reaction");
            String emoji = item.getAsString();
            if (!canonical.reactions().containsKey(emoji) || !own.add(emoji)) throw new IllegalArgumentException("invalid own reaction");
        }
        return new Message(canonical, own);
    }
    public Message decodeMessage(JsonObject value) { return parse(value); }
    private static long number(JsonElement value) {
        if (value == null || !value.toString().matches("[0-9]{1,19}")) throw new IllegalArgumentException("invalid native number");
        long number = value.getAsLong();
        if (number < 0) throw new IllegalArgumentException("invalid native number");
        return number;
    }
    private static boolean bool(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean())
            throw new IllegalArgumentException("invalid native boolean");
        return value.getAsBoolean();
    }
    private static String key(String value) {
        if (value == null || !value.matches("[A-Za-z0-9_.:-]{1,128}")) throw new IllegalArgumentException("invalid native key");
        return value;
    }
}
