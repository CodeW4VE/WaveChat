package xyz.w4ve.wavemotes.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Paired instance role; credentials cannot be used as a player or another target. */
public final class NativeTransport implements AutoCloseable {
    public record Delivery(long id, String lease, long expires, List<UUID> players, String kind,
                           NativeMessage payload, Map<UUID,String> contexts) {
        public String message() { return payload.id(); }
        public String channel() { return payload.channel(); }
        public String name() { return payload.name(); }
        public String body() { return payload.body(); }
        public boolean deleted() { return payload.deleted(); }
        @Override public String toString() { return "Delivery[id=" + id + ", kind=" + kind + "]"; }
    }
    private final IdentityBinding binding;
    private String token = "";
    private long expires;
    private boolean closed;
    public NativeTransport(IdentityBinding binding) { this.binding = java.util.Objects.requireNonNull(binding); }
    private synchronized void checkOpen() throws IOException { if (closed) throw new IOException("native transport stopped"); }
    private void session() throws Exception {
        synchronized (this) { checkOpen(); if (!token.isEmpty() && expires > System.currentTimeMillis()/1000 + 30) return; }
        var body = new JsonObject(); body.addProperty("proof", binding.instanceProof(System.currentTimeMillis()/1000));
        var session = NativeHttp.request(URI.create(binding.hub() + "/v2/chat/transport/session"), "", body);
        String bearer = session.get("token").getAsString();
        long expiry = integer(session, "expires"), now = System.currentTimeMillis()/1000;
        if (!"instance".equals(session.get("kind").getAsString())
                || !binding.community().equals(session.get("community").getAsString())
                || !binding.instance().equals(session.get("instance").getAsString())
                || !bearer.matches("[A-Za-z0-9_-]{16,128}") || expiry <= now || expiry > now + 600)
            throw new IOException("invalid native instance session");
        synchronized (this) { checkOpen(); token = bearer; expires = expiry; }
    }
    private JsonObject call(String path, JsonObject body) throws Exception {
        session(); String bearer;
        synchronized (this) { checkOpen(); bearer = token; }
        try {
            var result = NativeHttp.request(URI.create(binding.hub() + "/v2/chat/transport/" + path), bearer, body);
            synchronized (this) { checkOpen(); }
            return result;
        } catch (NativeHttp.Refused denied) {
            if (denied.status == 401) synchronized (this) { token = ""; expires = 0; }
            throw denied;
        }
    }
    public List<Delivery> claim(List<UUID> connected) throws Exception {
        return claim(connected, null);
    }
    public List<Delivery> claim(Map<UUID,String> connected) throws Exception {
        var snapshot = Map.copyOf(connected);
        return claim(List.copyOf(snapshot.keySet()), snapshot);
    }
    private List<Delivery> claim(List<UUID> connected, Map<UUID,String> contexts) throws Exception {
        if (connected == null || connected.size() > 100) throw new IllegalArgumentException("invalid roster");
        var roster = new JsonArray(); connected.forEach(id -> roster.add(id.toString().replace("-", "")));
        var body = new JsonObject(); body.add("players", roster);
        if (contexts != null) body.add("contexts", contextJson(contexts, connected));
        var values = call("claim", body).getAsJsonArray("deliveries");
        if (values == null || values.size() > 20) throw new IOException("invalid delivery batch");
        var result = new ArrayList<Delivery>(); var ids = new HashSet<Long>();
        for (var item : values) {
            var value = item.getAsJsonObject(); var payload = value.getAsJsonObject("payload");
            long id = integer(value, "id"), until = integer(value, "expires");
            String lease = value.get("lease").getAsString(), kind = value.get("kind").getAsString();
            if (id < 1 || !ids.add(id) || !lease.matches("[A-Za-z0-9_-]{16,128}")
                    || !List.of("created", "edited", "deleted", "reaction").contains(kind)
                    || until <= System.currentTimeMillis()/1000 || until > System.currentTimeMillis()/1000 + 60
                    || !binding.community().equals(payload.get("community").getAsString()))
                throw new IOException("invalid delivery identity");
            var players = players(value.getAsJsonArray("players"), connected);
            var returnedContexts = value.has("contexts") ? value.getAsJsonObject("contexts") : new JsonObject();
            var scopedContexts = new java.util.HashMap<UUID,String>();
            for (UUID player : players) {
                String key = player.toString().replace("-", "");
                if (contexts != null) {
                    if (!returnedContexts.has(key) || !contexts.get(player).equals(returnedContexts.get(key).getAsString()))
                        throw new IOException("delivery connection context mismatch");
                    scopedContexts.put(player, contexts.get(player));
                }
            }
            if (returnedContexts.size() != scopedContexts.size()) throw new IOException("unexpected delivery contexts");
            NativeMessage message = NativeMessage.parse(payload);
            result.add(new Delivery(id, lease, until, players, kind, message, Map.copyOf(scopedContexts)));
        }
        return List.copyOf(result);
    }
    public List<UUID> validate(Delivery delivery) throws Exception {
        if (!delivery.contexts().isEmpty()) throw new IOException("current connection roster is required");
        return players(call("validate", reference(delivery)).getAsJsonArray("players"), delivery.players());
    }
    public List<UUID> validate(Delivery delivery, Map<UUID,String> connected) throws Exception {
        var snapshot = Map.copyOf(connected);
        var body = reference(delivery); body.add("contexts", contextJson(snapshot, delivery.players()));
        var allowed = players(call("validate", body).getAsJsonArray("players"), delivery.players());
        for (UUID player : allowed) if (!java.util.Objects.equals(snapshot.get(player), delivery.contexts().get(player)))
            throw new IOException("recipient reconnected after claim");
        return allowed;
    }
    public void receipt(Delivery delivery) throws Exception {
        var body = reference(delivery); var players = new JsonArray();
        delivery.players().forEach(id -> players.add(id.toString().replace("-", ""))); body.add("players", players);
        if (!call("receipt", body).get("acknowledged").getAsBoolean()) throw new IOException("delivery not acknowledged");
    }
    /** Live companion-only compatibility path. Historical platform captures
     * must use their stored event IDs, never a newly minted player proof. */
    public void capture(UUID player, String name, String channel, String text, String nonce) throws Exception {
        capture(player, name, "", channel, text, nonce);
    }
    /** Returns the hub's id for the message. */
    public String capture(UUID player, String name, String connection, String channel, String text, String nonce) throws Exception {
        var body = new JsonObject(); body.addProperty("proof", binding.proof(player, name, connection, System.currentTimeMillis()/1000));
        body.addProperty("channel", channel); body.addProperty("body", text); body.addProperty("nonce", nonce);
        var response = call("capture", body);
        if (!binding.community().equals(response.get("community").getAsString())
                || !binding.instance().equals(response.get("origin").getAsString())
                || !("minecraft:" + player.toString().replace("-", "")).equals(response.get("subject").getAsString()))
            throw new IOException("captured message identity mismatch");
        String id = response.has("id") ? response.get("id").getAsString() : "";
        if (!id.matches("[A-Za-z0-9_.:-]{1,128}")) throw new IOException("captured message has no id");
        return id;
    }
    public void started() throws Exception { call("start", new JsonObject()); }
    /** One of this server's own lines (a join, a death), already shown here. */
    public void system(String channel, String name, String text, String nonce) throws Exception {
        var body = new JsonObject(); body.addProperty("channel", channel); body.addProperty("name", name);
        body.addProperty("text", text); body.addProperty("nonce", nonce);
        call("system", body);
    }
    public void left(UUID player) throws Exception {
        var body = new JsonObject(); body.addProperty("player", player.toString().replace("-", "")); call("leave", body);
    }
    public void left(UUID player, String connection) throws Exception {
        if (connection == null || !connection.matches("[0-9a-f]{32}")) throw new IllegalArgumentException("invalid leaving connection");
        var body = new JsonObject(); body.addProperty("player", player.toString().replace("-", ""));
        body.addProperty("connection", connection); call("leave", body);
    }
    private static JsonObject contextJson(Map<UUID,String> contexts, List<UUID> roster) {
        if (contexts.size() > 100) throw new IllegalArgumentException("invalid connected contexts");
        var result = new JsonObject();
        for (var entry : contexts.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null || !entry.getValue().matches("[0-9a-f]{32}"))
                throw new IllegalArgumentException("invalid connected context");
            if (roster.contains(entry.getKey())) result.addProperty(entry.getKey().toString().replace("-", ""), entry.getValue());
        }
        return result;
    }
    private static JsonObject reference(Delivery delivery) {
        var body = new JsonObject(); body.addProperty("id", delivery.id()); body.addProperty("lease", delivery.lease()); return body;
    }
    private static List<UUID> players(JsonArray values, List<UUID> roster) throws IOException {
        if (values == null || values.size() > 100) throw new IOException("invalid recipients");
        var result = new ArrayList<UUID>(); var unique = new HashSet<UUID>();
        for (var value : values) {
            String text = value.getAsString();
            if (!text.matches("[0-9a-f]{32}")) throw new IOException("invalid recipient UUID");
            UUID id = UUID.fromString(text.substring(0,8) + "-" + text.substring(8,12) + "-" + text.substring(12,16) + "-" + text.substring(16,20) + "-" + text.substring(20));
            if (!roster.contains(id) || !unique.add(id)) throw new IOException("recipient outside connected roster");
            result.add(id);
        }
        return List.copyOf(result);
    }
    private static long integer(JsonObject value, String field) throws IOException {
        if (!value.get(field).toString().matches("[0-9]{1,18}")) throw new IOException("invalid delivery integer");
        return value.get(field).getAsLong();
    }
    @Override public synchronized void close() { closed = true; token = ""; expires = 0; }
}
