import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.Map;
import xyz.w4ve.wavemotes.client.chat.NativeTimeline;
import xyz.w4ve.wavemotes.server.NativeMessage;
import xyz.w4ve.wavemotes.server.NativeProvenance;

/** HTTP history uses the canonical model too; no author/text correlation. */
public final class NativeTimelineCheck {
    private static JsonObject message(char id, long sequence, String event, int revision, String body) {
        var canonical = new NativeMessage("qa", "m_" + String.valueOf(id).repeat(32), "general",
            "minecraft:" + "a".repeat(32), "Same name", "smp", body, "", sequence, 1000, revision,
            body.isEmpty(), Map.of(), new NativeProvenance("game-capture", "b".repeat(32), event,
                "c".repeat(32), "d".repeat(64)));
        var value = canonical.toJson(); value.add("own_reactions", new JsonArray()); return value;
    }
    private static JsonObject snapshot(JsonObject... messages) {
        var feed = new JsonObject(); feed.addProperty("generation", "first"); feed.addProperty("cursor", 2);
        feed.addProperty("reset", true); feed.add("events", new JsonArray());
        var values = new JsonArray(); for (var message : messages) values.add(message);
        feed.add("messages", values); return feed;
    }
    private static JsonObject update(JsonObject message, long cursor, String kind) {
        var feed = snapshot(); feed.addProperty("reset", false); feed.addProperty("cursor", cursor);
        var event = new JsonObject(); event.addProperty("cursor", cursor); event.addProperty("kind", kind);
        event.addProperty("message", message.get("id").getAsString()); event.addProperty("channel", "general");
        event.add("payload", message); feed.getAsJsonArray("events").add(event); return feed;
    }
    private static void require(boolean ok, String reason) { if (!ok) throw new AssertionError(reason); }
    private static void refused(NativeTimeline timeline, JsonObject feed) {
        try { timeline.apply(feed); throw new AssertionError("invalid native timeline accepted"); }
        catch (IllegalArgumentException expected) {}
    }
    public static void main(String[] args) {
        var timeline = new NativeTimeline("qa");
        var first = message('1', 1, "e".repeat(32), 1, "same text");
        var second = message('2', 2, "f".repeat(32), 1, "same text");
        timeline.apply(snapshot(first, second));
        String id = first.get("id").getAsString();
        require(timeline.messages("general").size() == 2, "same author/text collapsed distinct IDs");
        require(timeline.message(id).provenance().event().equals("e".repeat(32))
                && timeline.message(id).createdMillis() == 1000, "history lost capture/time");
        var reaction = first.deepCopy(); reaction.addProperty("revision", 2);
        reaction.getAsJsonObject("reactions").addProperty("heart", 1); reaction.getAsJsonArray("own_reactions").add("heart");
        timeline.apply(update(reaction, 3, "reaction"));
        require(timeline.message(id).body().equals("same text") && timeline.message(id).ownReactions().contains("heart"), "reaction altered text or lost own reaction");
        var invalid = reaction.deepCopy(); invalid.addProperty("body", "conflicting body");
        refused(timeline, update(invalid, 4, "edited"));
        require(timeline.cursor() == 3 && timeline.message(id).body().equals("same text"), "failed event mutated history");
        invalid = second.deepCopy(); invalid.addProperty("created_ms", "1000");
        refused(timeline, snapshot(first, invalid));
        require(timeline.cursor() == 3 && timeline.messages("general").size() == 2, "failed reset mutated history");
        invalid = second.deepCopy(); invalid.getAsJsonObject("provenance").addProperty("event", "bad");
        refused(timeline, snapshot(first, invalid));
        var deleted = message('1', 1, "e".repeat(32), 3, "");
        timeline.apply(update(deleted, 4, "deleted"));
        require(timeline.message(id).deleted() && timeline.message(id).body().isEmpty()
                && timeline.message(id).provenance().signatureHash().equals("d".repeat(64)), "deleted line lost capture identity");
        require(timeline.message(second.get("id").getAsString()).body().equals("same text"), "deletion touched identical other text");
        var revoked = snapshot(); revoked.addProperty("generation", "policy-changed"); timeline.apply(revoked);
        require(timeline.messages("general").isEmpty(), "policy reset retained private history");
        var legacy = first.deepCopy(); legacy.remove("provenance"); timeline.apply(snapshot(legacy));
        require(timeline.message(id).provenance().kind().equals("unattributed"), "old row invented capture identity");
        System.out.println("native timeline: canonical source references, identical-text separation, immutable history, strict payloads, revision conflicts, reaction/deletion and revocation reset passed; no GL claim");
    }
}
