package xyz.w4ve.wavemotes.server;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.Map;
import java.util.TreeMap;

/** Immutable shared message provenance. A display name or matching text never
 * substitutes for community + opaque ID + revision. No credentials are copied. */
public record NativeMessage(String community, String id, String channel, String subject,
                            String name, String origin, String body, String replyTo,
                            long sequence, long createdMillis, int revision, boolean deleted,
                            Map<String,Integer> reactions, NativeProvenance provenance) {
    public NativeMessage { reactions = Map.copyOf(reactions); }

    public static NativeMessage parse(JsonObject value) {
        String community = key(string(value, "community")), id = messageId(string(value, "id"));
        String channel = key(string(value, "channel")), subject = key(string(value, "subject"));
        String name = string(value, "name"), origin = key(string(value, "origin")), body = string(value, "body");
        if (name.isEmpty() || name.codePointCount(0, name.length()) > 64 || body.codePointCount(0, body.length()) > 8000)
            throw new IllegalArgumentException("invalid native message content");
        JsonElement deletedValue = value.get("deleted");
        if (deletedValue == null || !deletedValue.isJsonPrimitive() || !deletedValue.getAsJsonPrimitive().isBoolean())
            throw new IllegalArgumentException("invalid native deletion flag");
        boolean deleted = deletedValue.getAsBoolean();
        if (deleted && !body.isEmpty()) throw new IllegalArgumentException("deleted native message retained body");
        JsonElement reply = value.get("reply_to");
        if (reply == null) throw new IllegalArgumentException("missing native reply field");
        String replyTo = reply.isJsonNull() ? "" : messageId(string(value, "reply_to"));
        long sequence = number(value.get("sequence"), 1, 9_007_199_254_740_991L);
        long created = number(value.get("created_ms"), 0, 9_007_199_254_740_991L);
        int revision = (int)number(value.get("revision"), 1, Integer.MAX_VALUE);
        JsonElement counts = value.get("reactions");
        if (counts == null || !counts.isJsonObject() || counts.getAsJsonObject().size() > 12)
            throw new IllegalArgumentException("invalid native reaction map");
        Map<String,Integer> reactions = new TreeMap<>();
        for (var item : counts.getAsJsonObject().entrySet()) {
            if (item.getKey().isEmpty() || item.getKey().codePointCount(0, item.getKey().length()) > 64)
                throw new IllegalArgumentException("invalid native reaction key");
            reactions.put(item.getKey(), (int)number(item.getValue(), 1, 100000));
        }
        return new NativeMessage(community, id, channel, subject, name, origin, body,
                                 replyTo, sequence, created, revision, deleted, reactions, NativeProvenance.parse(value.get("provenance")));
    }

    /** Stable field/reaction order, for a durable dispatch fingerprint. */
    public JsonObject toJson() {
        var value = new JsonObject();
        value.addProperty("community", community); value.addProperty("id", id);
        value.addProperty("channel", channel); value.addProperty("subject", subject);
        value.addProperty("name", name); value.addProperty("origin", origin); value.addProperty("body", body);
        if (replyTo.isEmpty()) value.add("reply_to", com.google.gson.JsonNull.INSTANCE);
        else value.addProperty("reply_to", replyTo);
        value.addProperty("sequence", sequence); value.addProperty("created_ms", createdMillis);
        value.addProperty("revision", revision); value.addProperty("deleted", deleted);
        var counts = new JsonObject();
        new TreeMap<>(reactions).forEach(counts::addProperty);
        value.add("reactions", counts);
        value.add("provenance", provenance.toJson());
        return value;
    }
    private static String string(JsonObject value, String name) {
        JsonElement item = value.get(name);
        if (item == null || !item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString())
            throw new IllegalArgumentException("invalid native string");
        return item.getAsString();
    }
    private static String key(String value) {
        if (!value.matches("[A-Za-z0-9_.:-]{1,128}")) throw new IllegalArgumentException("invalid native identity key");
        return value;
    }
    private static String messageId(String value) {
        if (!value.matches("m_[0-9a-f]{32}")) throw new IllegalArgumentException("invalid native message identity");
        return value;
    }
    private static long number(JsonElement value, long minimum, long maximum) {
        if (value == null || !value.toString().matches("[0-9]{1,19}")) throw new IllegalArgumentException("invalid native integer");
        final long number;
        try { number = Long.parseLong(value.toString()); }
        catch (NumberFormatException invalid) { throw new IllegalArgumentException("invalid native integer"); }
        if (number < minimum || number > maximum) throw new IllegalArgumentException("native integer outside range");
        return number;
    }
    @Override public String toString() { return "NativeMessage[id=" + id + ", revision=" + revision + "]"; }
}
