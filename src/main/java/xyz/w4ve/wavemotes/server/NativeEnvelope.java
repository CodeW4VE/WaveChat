package xyz.w4ve.wavemotes.server;

import com.google.gson.JsonObject;
import java.util.Set;

/** No credentials; bound to the current community, instance and recipient connection. */
public record NativeEnvelope(String kind, NativeMessage message) {
    public static NativeEnvelope parse(JsonObject value, String community, String instance, String connection) {
        if (!"2".equals(value.get("protocol").toString()) || !connection.matches("[0-9a-f]{32}")
                || !instance.equals(string(value, "instance")) || !connection.equals(string(value, "connection")))
            throw new IllegalArgumentException("native envelope context mismatch");
        String kind = string(value, "kind");
        if (!Set.of("created", "edited", "reaction", "deleted").contains(kind))
            throw new IllegalArgumentException("unknown native envelope kind");
        NativeMessage message = NativeMessage.parse(value.getAsJsonObject("message"));
        if (!community.equals(message.community())) throw new IllegalArgumentException("native envelope community mismatch");
        return new NativeEnvelope(kind, message);
    }
    private static String string(JsonObject value, String field) {
        var item = value.get(field);
        if (item == null || !item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString())
            throw new IllegalArgumentException("invalid native envelope string");
        return item.getAsString();
    }
}
