import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.Map;
import xyz.w4ve.wavemotes.client.chat.NativeHistory;
import xyz.w4ve.wavemotes.server.NativeMessage;
import xyz.w4ve.wavemotes.server.NativeProvenance;

public final class NativeHistoryCheck {
    private static JsonObject message(int index, int revision, String body) {
        var value = new NativeMessage("qa", "m_" + String.format("%032x", index), "general",
            "minecraft:" + "a".repeat(32), "Alice", "smp", body, "", index, 1000, revision,
            body.isEmpty(), Map.of(), NativeProvenance.unattributed()).toJson();
        value.add("own_reactions", new JsonArray()); return value;
    }
    private static JsonObject page() {
        var p = new JsonObject(); p.addProperty("generation", "g"); p.addProperty("channel", "general");
        p.addProperty("before", 60); p.addProperty("cursor", 100); p.addProperty("next_before", 10); p.addProperty("more", true);
        var values = new JsonArray(); for (int i=10;i<60;i++) values.add(message(i,1,"old " + i));
        p.add("messages",values); return p;
    }
    private static JsonObject feed(JsonObject message) {
        var p = new JsonObject(); p.addProperty("generation", "g"); p.addProperty("reset", false);
        var values = new JsonArray(); var event = new JsonObject(); event.add("message", message.get("id"));
        event.add("payload", message); values.add(event); p.add("events",values); return p;
    }
    private static void require(boolean ok) { if (!ok) throw new AssertionError("history invariant failed"); }
    private static void refused(NativeHistory history, JsonObject p) {
        try { history.page(p,"general",60,"g",100); throw new AssertionError("unsafe history accepted"); }
        catch (IllegalArgumentException expected) {}
        require(history.messages("general").size()==50);
    }
    public static void main(String[] args) {
        var h = new NativeHistory("qa"); h.page(page(),"general",60,"g",100);
        require(h.active("general") && h.more("general") && !h.active("private"));
        var bad=page(); bad.addProperty("cursor",99); refused(h,bad);
        bad=page(); bad.addProperty("generation","revoked"); refused(h,bad);
        bad=page(); bad.addProperty("channel","private"); refused(h,bad);
        bad=page(); bad.getAsJsonArray("messages").add(message(60,1,"overflow")); refused(h,bad);
        bad=page(); bad.getAsJsonArray("messages").set(1,message(10,1,"duplicate")); refused(h,bad);
        var deleted=message(10,2,""); h.feed(feed(deleted));
        String id=deleted.get("id").getAsString(); require(h.message(id).deleted() && h.message(id).body().isEmpty());
        h.feed(feed(message(10,1,"old"))); require(h.message(id).deleted());
        try { h.feed(feed(message(10,2,"conflict"))); throw new AssertionError("conflict accepted"); }
        catch (IllegalArgumentException expected) {}
        require(h.message(id).deleted());
        var reset=feed(deleted); reset.addProperty("generation","revoked"); h.feed(reset);
        require(!h.active("general") && h.message(id)==null && h.messages("general").isEmpty());
        System.out.println("Native history: bounded pages, cursor/generation/channel fences, atomic rejection, deletion/revision updates and revocation passed");
    }
}
