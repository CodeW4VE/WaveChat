import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Path;
import java.util.UUID;
import xyz.w4ve.wavemotes.server.IdentityBinding;
import xyz.w4ve.wavemotes.client.hub.NativeConnection;
import xyz.w4ve.wavemotes.client.chat.NativeTimeline;
import xyz.w4ve.wavemotes.server.NativeTransport;

/** Real TLS/HTTP fixture client. No game/GL launch or credential output. */
public final class NativeConnectionCheck {
    public static void main(String[] args) throws Exception {
        IdentityBinding binding = IdentityBinding.load(Path.of(args[0]));
        UUID alice = UUID.fromString("466a0fbd-7b87-431c-ab58-c1887f577deb");
        String firstContext = "a".repeat(32), secondContext = "b".repeat(32);
        NativeConnection connection = new NativeConnection(binding.announcement(), alice);
        connection.verify();
        connection.exchange(binding.proof(alice, "Alice", firstContext, System.currentTimeMillis()/1000));
        require(connection.ready(), "session unavailable");
        require(connection.connectionContext().equals(firstContext), "player connection context lost");
        require(connection.channels().getAsJsonArray("channels").size() == 1, "wrong channel directory");
        var message = connection.publish("general", "HTTPS native", "create", null);
        String id = message.get("id").getAsString();
        require(id.startsWith("m_"), "native reference was not opaque");
        var reply = connection.publish("general", "reply", "reply", id);
        require(reply.get("reply_to").getAsString().equals(id), "reply reference lost");
        UUID bobId = UUID.randomUUID();
        NativeConnection bob = new NativeConnection(binding.announcement(), bobId);
        bob.verify();
        try { bob.exchange(binding.proof(alice, "Alice", System.currentTimeMillis()/1000)); throw new AssertionError("cross-account proof sent"); }
        catch (java.io.IOException expected) {}
        bob.exchange(binding.proof(bobId, "Bob", System.currentTimeMillis()/1000));
        try { bob.edit(id, "not mine", 1, "forged-edit"); throw new AssertionError("another actor edited the message"); }
        catch (NativeConnection.Refused denied) { require(denied.status == 403, "ownership denial changed"); }
        bob.sync();
        require(bob.messages("general").size() == 2, "fixture history missing before context change");
        bob.exchange(binding.proof(bobId, "Bob", "c".repeat(32), System.currentTimeMillis()/1000));
        require(bob.messages("general").isEmpty() && !bob.viewReady(), "changed connection retained an old cached view");
        bob.close();
        var edited = connection.edit(id, "edited", 1, "edit");
        require(edited.get("revision").getAsInt() == 2, "edit revision mismatch");
        var reacted = connection.react(id, "♥", true, "react");
        require(reacted.getAsJsonObject("reactions").get("♥").getAsInt() == 1, "reaction lost");
        var deleted = connection.delete(id, 3, "delete");
        require(deleted.get("deleted").getAsBoolean() && deleted.get("body").getAsString().isEmpty(), "delete failed");
        var feed = connection.events(0, "");
        connection.sync();
        require(connection.messages("general").size() == 2, "connection history did not sync");
        require(feed.get("reset").getAsBoolean(), "initial view did not reset");
        NativeTimeline timeline = new NativeTimeline(connection.community());
        timeline.apply(feed);
        require(timeline.message(id).deleted() && timeline.message(id).body().isEmpty(), "deleted history returned");
        require(timeline.message(reply.get("id").getAsString()).replyTo().equals(id), "timeline lost opaque reply");
        JsonObject wrong = feed.deepCopy();
        wrong.getAsJsonArray("messages").get(0).getAsJsonObject().addProperty("community", "another");
        try { timeline.apply(wrong); throw new AssertionError("cross-community feed accepted"); }
        catch (IllegalArgumentException expected) {}
        require(timeline.messages("general").size() == 2, "invalid feed mutated history");
        var fresh = connection.publish("general", "new event", "event", null);
        connection.refreshView();
        require(connection.viewReady() && connection.visibleChannels().size() == 1, "native channel view unavailable");
        try (var transport = new NativeTransport(binding)) {
            var roster = java.util.Map.of(alice, firstContext);
            var deliveries = transport.claim(roster);
            require(!deliveries.isEmpty(), "paired instance did not receive player HTTP creation");
            for (var delivery : deliveries) {
                require(delivery.payload().revision() >= 1 && delivery.payload().sequence() >= 1,
                        "transport discarded canonical revision/sequence");
                require(delivery.payload().provenance().kind().equals("native"), "native provenance lost across HTTPS transport");
                try { transport.validate(delivery); throw new AssertionError("scoped delivery accepted an absent context roster"); }
                catch (java.io.IOException expected) {}
                require(transport.validate(delivery, roster).equals(java.util.List.of(alice)), "delivery audience mismatch");
                transport.receipt(delivery); transport.receipt(delivery);
            }
            require(transport.claim(roster).isEmpty(), "acknowledged delivery replayed");
            transport.capture(alice, "Alice", firstContext, "general", "captured game fixture", "capture-fixture");
            require(transport.claim(roster).isEmpty(), "captured game chat echoed to its instance");
            connection.setFilter("discord", "session");
            require(connection.filters().getAsJsonArray("filters").size() == 1, "temporary filter not saved");
            NativeConnection reconnected = new NativeConnection(binding.announcement(), alice);
            reconnected.verify();
            reconnected.exchange(binding.proof(alice, "Alice", secondContext, System.currentTimeMillis()/1000));
            require(reconnected.filters().getAsJsonArray("filters").isEmpty(), "new connection inherited old temporary filter");
            reconnected.setFilter("discord", "session");
            transport.left(alice, firstContext);
            require(connection.filters().getAsJsonArray("filters").isEmpty(), "leave retained temporary filter");
            require(reconnected.filters().getAsJsonArray("filters").size() == 1, "old leave cleared the new connection filter");
            transport.left(alice, secondContext);
            reconnected.close();
            connection.setFilter("discord", "forever");
            connection.setFilter("discord", "session");
            transport.started();
            require(connection.filters().getAsJsonArray("filters").size() == 1, "restart erased permanent filter");
            connection.setFilter("discord", "on");
            connection.publish("general", "not for the next connection", "old-context", null);
            var oldDelivery = transport.claim(roster).getFirst();
            var moved = java.util.Map.of(alice, secondContext);
            require(transport.validate(oldDelivery, moved).isEmpty(), "reconnected UUID received old delivery");
            transport.receipt(oldDelivery);
            require(transport.claim(moved).isEmpty(), "old delivery replayed to new connection");
        }
        timeline.apply(connection.events(timeline.cursor(), timeline.generation()));
        require(timeline.message(fresh.get("id").getAsString()) != null, "incremental event lost");
        JsonObject revoked = feed.deepCopy();
        revoked.addProperty("generation", "changed-policy"); revoked.add("messages", new com.google.gson.JsonArray());
        timeline.apply(revoked);
        require(timeline.messages("general").isEmpty(), "revoked-view reset retained content");
        try { connection.publish("private", "must not send", "private", null); throw new AssertionError("private channel allowed"); }
        catch (NativeConnection.Refused denied) { require(denied.status == 403, "private denial changed"); }
        connection.close();
        require(connection.messages("general").isEmpty(), "closed connection retained visible history");
        try { connection.events(0, ""); throw new AssertionError("closed connection used"); }
        catch (java.io.IOException expected) {}
        JsonObject unsafe = JsonParser.parseString(binding.announcement()).getAsJsonObject();
        unsafe.addProperty("hub", "http://localhost");
        try { new NativeConnection(unsafe.toString(), alice); throw new AssertionError("plaintext discovery accepted"); }
        catch (IllegalArgumentException expected) {}
        System.out.println("Native TLS/session/channels/messages/reply/edit/react/delete/timeline/reset/account/close checks passed");
    }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
