package xyz.w4ve.wavemotes.server;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.Set;

/** Correlation with a stored platform capture, never a bearer or a claim that
 * this client independently authenticated a Mojang signature. */
public record NativeProvenance(String kind, String boot, String event, String connection, String signatureHash) {
    public NativeProvenance {
        if ("game-capture".equals(kind)) {
            hex(boot, 32); hex(event, 32); hex(connection, 32);
            if (signatureHash == null || (!signatureHash.isEmpty() && !signatureHash.matches("[0-9a-f]{64}")))
                throw new IllegalArgumentException("invalid capture signature correlation");
        } else if (!Set.of("native", "unattributed").contains(kind)
                   || !"".equals(boot) || !"".equals(event) || !"".equals(connection) || !"".equals(signatureHash)) {
            throw new IllegalArgumentException("invalid native provenance");
        }
    }
    public static NativeProvenance unattributed() { return new NativeProvenance("unattributed", "", "", "", ""); }
    public static NativeProvenance parse(JsonElement item) {
        if (item == null) return unattributed();
        if (!item.isJsonObject()) throw new IllegalArgumentException("invalid native provenance shape");
        JsonObject value = item.getAsJsonObject();
        String kind = string(value, "kind");
        if (kind.equals("game-capture")) {
            if (!value.keySet().equals(Set.of("kind", "boot", "event", "connection", "signature_sha256")))
                throw new IllegalArgumentException("invalid capture provenance fields");
            return new NativeProvenance(kind, string(value, "boot"), string(value, "event"),
                                        string(value, "connection"), string(value, "signature_sha256"));
        }
        if (value.size() != 1) throw new IllegalArgumentException("unexpected native provenance fields");
        return new NativeProvenance(kind, "", "", "", "");
    }
    public JsonObject toJson() {
        var value = new JsonObject(); value.addProperty("kind", kind);
        if (kind.equals("game-capture")) {
            value.addProperty("boot", boot); value.addProperty("event", event);
            value.addProperty("connection", connection); value.addProperty("signature_sha256", signatureHash);
        }
        return value;
    }
    private static void hex(String value, int size) {
        if (value == null || !value.matches("[0-9a-f]{" + size + "}")) throw new IllegalArgumentException("invalid capture reference");
    }
    private static String string(JsonObject value, String field) {
        JsonElement item = value.get(field);
        if (item == null || !item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString())
            throw new IllegalArgumentException("invalid provenance string");
        return item.getAsString();
    }
}
