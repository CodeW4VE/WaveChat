import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import xyz.w4ve.wavemotes.server.NativeMessage;
import xyz.w4ve.wavemotes.server.NativeEnvelope;

/** Message identity/provenance survives parsing without copying credentials or
 * weakening IDs/revisions to author/text matching. No game/GL or online auth. */
public final class NativeMessageCheck {
    private static JsonObject sample() {
        return JsonParser.parseString("{\"community\":\"alpha\",\"id\":\"m_" + "a".repeat(32) + "\","
            + "\"channel\":\"general\",\"subject\":\"minecraft:" + "b".repeat(32) + "\",\"name\":\"Fixture\","
            + "\"origin\":\"smp\",\"body\":\"private fixture body\",\"reply_to\":null,\"sequence\":7,\"created_ms\":1000000,"
            + "\"revision\":3,\"deleted\":false,\"reactions\":{\"z\":2,\"a\":1},\"provenance\":{\"kind\":\"game-capture\","
            + "\"boot\":\"" + "c".repeat(32) + "\",\"event\":\"" + "d".repeat(32) + "\",\"connection\":\"" + "e".repeat(32)
            + "\",\"signature_sha256\":\"" + "f".repeat(64) + "\"}}").getAsJsonObject();
    }
    private static void require(boolean ok, String reason) { if (!ok) throw new AssertionError(reason); }
    private static void refused(JsonObject value) {
        try { NativeMessage.parse(value); throw new AssertionError("malformed message accepted"); }
        catch (IllegalArgumentException expected) {}
    }
    public static void main(String[] args) {
        var original = sample(); original.addProperty("token", "never-copy-a-credential");
        var message = NativeMessage.parse(original);
        require(message.revision() == 3 && message.sequence() == 7, "revision/sequence lost");
        require(message.provenance().event().equals("d".repeat(32)) && message.provenance().signatureHash().equals("f".repeat(64)), "source correlation lost");
        require(!message.toJson().has("token") && !message.toString().contains("private fixture body"), "unknown credential/content leaked");
        require(NativeMessage.parse(message.toJson()).equals(message), "message roundtrip changed provenance");
        var reversed = sample(); var counts = new JsonObject(); counts.addProperty("a", 1); counts.addProperty("z", 2);
        reversed.add("reactions", counts);
        require(NativeMessage.parse(reversed).toJson().toString().equals(message.toJson().toString()), "reaction order changed durable fingerprint");
        try { message.reactions().put("other", 1); throw new AssertionError("mutable reaction map escaped"); }
        catch (UnsupportedOperationException expected) {}
        for (String field : new String[]{"revision", "sequence", "created_ms"}) {
            var invalid = sample(); invalid.addProperty(field, true); refused(invalid);
            invalid = sample(); invalid.addProperty(field, "3"); refused(invalid);
            invalid = sample(); invalid.addProperty(field, 1.5); refused(invalid);
        }
        for (String field : new String[]{"community", "id", "channel", "subject", "name", "origin", "body"}) {
            var invalid = sample(); invalid.addProperty(field, 1); refused(invalid);
        }
        var invalid = sample(); invalid.addProperty("id", "1234567890"); refused(invalid);
        invalid = sample(); invalid.addProperty("revision", 2147483648L); refused(invalid);
        invalid = sample(); invalid.addProperty("sequence", 9007199254740992L); refused(invalid);
        invalid = sample(); invalid.addProperty("deleted", true); refused(invalid);
        invalid = sample(); invalid.getAsJsonObject("provenance").addProperty("connection", "wrong"); refused(invalid);
        invalid = sample(); invalid.getAsJsonObject("provenance").addProperty("signature_sha256", "wrong"); refused(invalid);
        invalid = sample(); invalid.getAsJsonObject("provenance").addProperty("token", "never-copy"); refused(invalid);
        var legacy = sample(); legacy.remove("provenance");
        require(NativeMessage.parse(legacy).provenance().kind().equals("unattributed"), "old payload invented capture provenance");
        var deleted = sample(); deleted.addProperty("deleted", true); deleted.addProperty("body", "");
        require(NativeMessage.parse(deleted).provenance().equals(message.provenance()), "deletion lost original source identity");
        var envelope = new JsonObject(); envelope.addProperty("protocol", 2); envelope.addProperty("instance", "smp");
        envelope.addProperty("connection", "a".repeat(32)); envelope.addProperty("kind", "created"); envelope.add("message", message.toJson());
        require(NativeEnvelope.parse(envelope, "alpha", "smp", "a".repeat(32)).message().equals(message), "native envelope lost canonical message");
        for (String[] scope : new String[][]{{"other", "smp", "a".repeat(32)}, {"alpha", "other", "a".repeat(32)}, {"alpha", "smp", "b".repeat(32)}}) {
            try { NativeEnvelope.parse(envelope, scope[0], scope[1], scope[2]); throw new AssertionError("cross-scope envelope accepted"); }
            catch (IllegalArgumentException expected) {}
        }
        envelope.addProperty("protocol", "2");
        try { NativeEnvelope.parse(envelope, "alpha", "smp", "a".repeat(32)); throw new AssertionError("string protocol accepted"); }
        catch (IllegalArgumentException expected) {}
        System.out.println("native message: immutable IDs/revisions/capture provenance, bounded types, redaction and stable fingerprints passed; no GL/online-auth claim");
    }
}
