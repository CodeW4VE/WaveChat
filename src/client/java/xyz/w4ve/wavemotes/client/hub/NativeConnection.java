package xyz.w4ve.wavemotes.client.hub;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import xyz.w4ve.wavemotes.server.NativeHttp;
import xyz.w4ve.wavemotes.client.chat.NativeTimeline;
import xyz.w4ve.wavemotes.client.chat.NativeHistory;

/** One connection/account/community. No global cache, disk credential or MW fallback. */
public final class NativeConnection implements AutoCloseable {
    public record Channel(String id, String name, boolean publish, boolean moderate) {}
    @FunctionalInterface public interface Transport {
        JsonObject request(URI url, String token, JsonObject body) throws Exception;
    }
    public static final class Refused extends IOException {
        public final int status;
        Refused(int status) { super("native chat request refused (" + status + ")"); this.status = status; }
    }
    private final String hub, community, instance, subject;
    private final Transport transport;
    private final NativeTimeline timeline;
    private final NativeHistory history;
    private String token = "";
    private String connectionContext = "";
    private long expires;
    private boolean verified, closed;
    private Hub services;
    private List<Channel> channelView = List.of();
    private long viewUpdated;
    private long viewVersion;
    private long sessionVersion;
    private final java.util.concurrent.locks.ReentrantLock refreshLock = new java.util.concurrent.locks.ReentrantLock();

    public NativeConnection(String announcement, UUID player) {
        this(announcement, player, NativeConnection::http);
    }
    public NativeConnection(String announcement, UUID player, Transport transport) {
        if (announcement == null || announcement.length() > 2048 || player == null || transport == null)
            throw new IllegalArgumentException("invalid native discovery");
        JsonObject json = JsonParser.parseString(announcement).getAsJsonObject();
        if (!"2".equals(json.get("protocol").toString()) || !"w4ve1".equals(json.get("proof").getAsString()))
            throw new IllegalArgumentException("unsupported native discovery");
        community = identifier(json.get("community").getAsString());
        instance = identifier(json.get("instance").getAsString());
        hub = json.get("hub").getAsString().replaceAll("/+$", "");
        URI url = URI.create(hub);
        if (!"https".equals(url.getScheme()) || url.getHost() == null || url.getUserInfo() != null
                || url.getQuery() != null || url.getFragment() != null)
            throw new IllegalArgumentException("native hub requires HTTPS");
        subject = "minecraft:" + player.toString().replace("-", "");
        this.transport = transport;
        timeline = new NativeTimeline(community);
        history = new NativeHistory(community);
    }

    public void verify() throws Exception {
        requireOpen();
        JsonObject hello = transport.request(URI.create(hub + "/hello"), "", null);
        if (!"wavechat-hub".equals(hello.get("software").getAsString())
                || !community.equals(hello.getAsJsonObject("native_chat").get("community").getAsString()))
            throw new IOException("native hub discovery does not match this community");
        // Service discovery belongs to this community, not to the native-chat
        // session. An authority outage must not turn music/uploads/DMs off.
        var capabilities = new java.util.HashSet<String>();
        for (var entry : hello.getAsJsonObject("capabilities").entrySet())
            if (entry.getValue().isJsonPrimitive() && entry.getValue().getAsJsonPrimitive().isBoolean()
                    && entry.getValue().getAsBoolean()) capabilities.add(entry.getKey());
        var endpoints = new java.util.HashMap<String,String>();
        for (var entry : hello.getAsJsonObject("endpoints").entrySet())
            if (entry.getValue().isJsonPrimitive() && entry.getValue().getAsJsonPrimitive().isString())
                endpoints.put(entry.getKey(), entry.getValue().getAsString());
        synchronized (this) { requireOpen(); services = new Hub(hub, "wavechat-hub", "", capabilities, endpoints); }
        if (!capabilities.contains("native_chat") || !"/v2/chat".equals(endpoints.get("chat")))
            throw new IOException("native chat is temporarily unavailable");
        synchronized (this) { requireOpen(); verified = true; }
    }

    public synchronized Hub services() { return closed ? null : services; }

    public void exchange(String proof) throws Exception {
        synchronized (this) { requireOpen(); if (!verified) throw new IOException("unverified native hub"); }
        if (proof == null || !proof.startsWith("w4ve1.") || proof.length() > 2048)
            throw new IOException("connected-player proof required");
        String proofConnection;
        try {
            String[] parts = proof.split("\\.", -1);
            if (parts.length != 3) throw new IllegalArgumentException();
            JsonObject claims = JsonParser.parseString(new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8)).getAsJsonObject();
            proofConnection = claims.has("connection") ? claims.get("connection").getAsString() : "";
            if (!proofConnection.isEmpty() && !proofConnection.matches("[0-9a-f]{32}")) throw new IllegalArgumentException();
            if (!community.equals(claims.get("community").getAsString())
                    || !instance.equals(claims.get("instance").getAsString())
                    || !"wavechat".equals(claims.get("audience").getAsString())
                    || !subject.equals("minecraft:" + claims.get("uuid").getAsString().replace("-", "")))
                throw new IllegalArgumentException();
        } catch (RuntimeException invalid) {
            // Inspect only routing claims; W4VE, not the client, verifies the MAC.
            throw new IOException("proof belongs to another connection or account");
        }
        JsonObject body = new JsonObject(); body.addProperty("proof", proof);
        JsonObject session = transport.request(URI.create(hub + "/v2/chat/session"), "", body);
        String bearer = session.get("token").getAsString();
        long expiry = session.get("expires").getAsLong();
        long now = System.currentTimeMillis() / 1000;
        if (!community.equals(session.get("community").getAsString())
                || !instance.equals(session.get("origin").getAsString())
                || !subject.equals(session.get("subject").getAsString())
                || !proofConnection.equals(session.has("connection") ? session.get("connection").getAsString() : "")
                || !bearer.matches("[A-Za-z0-9_-]{16,128}") || expiry <= now || expiry > now + 1200)
            throw new IOException("native session does not match connected account");
        synchronized (this) {
            requireOpen();
            if (!connectionContext.equals(proofConnection)) { sessionVersion++; timeline.clear(); history.clear(); channelView = List.of(); viewUpdated = 0; }
            token = bearer; expires = expiry; connectionContext = proofConnection;
        }
    }

    public synchronized boolean ready() { return !closed && !token.isEmpty() && expires > System.currentTimeMillis()/1000; }
    public synchronized boolean needsRefresh() { return !closed && verified && expires < System.currentTimeMillis()/1000 + 60; }
    public String community() { return community; }
    public String instance() { return instance; }
    /** Discord picture of a bridged author (hub /v1/discord-avatars), or null if it has none. Off the game thread. */
    public String discordAvatar(String discordId) throws Exception {
        if (!discordId.matches("[0-9]{1,20}")) return null;
        try {
            var answer = transport.request(URI.create(hub + "/v1/discord-avatars/" + discordId), "", null);
            return answer.has("url") && answer.get("url").isJsonPrimitive() ? answer.get("url").getAsString() : null;
        } catch (Refused refused) { return null; }
    }
    public String subject() { return subject; }
    public synchronized String connectionContext() { return ready() ? connectionContext : ""; }
    public JsonObject channels() throws Exception { return request("/channels", null); }

    /** One line in the player's own language, by the hub's translation piece. */
    public String translate(String text, String target) throws Exception { return translate(text, "auto", target); }

    /** What the player writes goes out from a language known to be theirs. */
    public String translate(String text, String source, String target) throws Exception {
        String bearer;
        synchronized (this) { requireOpen(); if (!ready()) throw new IOException("native player session unavailable"); bearer = token; }
        var body = new JsonObject();
        body.addProperty("text", text); body.addProperty("source", source); body.addProperty("target", target);
        return transport.request(URI.create(hub + "/v2/translate"), bearer, body).get("translation").getAsString();
    }

    // The community's servers by name (`smp`, `cmp`), so a line from another
    // server says where it came from. Public on the hub, read off-thread.
    public record ServerTag(String label, String color) {}
    private volatile Map<String,String> serverNames = Map.of();
    private volatile Map<String,ServerTag> serverTags = Map.of();
    private volatile long serverNamesFetched;
    public Map<String,String> serverNames() { return serverNames; }
    public Map<String,ServerTag> serverTags() { return serverTags; }
    public void refreshServerNames() {
        if (System.currentTimeMillis() - serverNamesFetched < 60_000) return;
        serverNamesFetched = System.currentTimeMillis();
        try {
            var fresh = new java.util.HashMap<String,String>();
            var tags = new java.util.HashMap<String,ServerTag>();
            for (var row : transport.request(URI.create(hub + "/v2/community/servers"), "", null).getAsJsonArray("servers")) {
                var server = row.getAsJsonObject();
                String id = server.get("instance").getAsString(), name = server.get("name").getAsString();
                if (!id.matches("[A-Za-z0-9_.:-]{1,128}") || !name.matches("[a-z0-9][a-z0-9_-]{0,23}")) continue;
                fresh.put(id, name);
                String label = server.has("label") ? server.get("label").getAsString() : name;
                String color = server.has("color") ? server.get("color").getAsString() : "gray";
                tags.put(id, new ServerTag(label.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,23}") ? label : name,
                    color.matches("[a-z_]{1,16}") ? color : "gray"));
            }
            serverNames = Map.copyOf(fresh);
            serverTags = Map.copyOf(tags);
        } catch (Exception older) { /* A hub without the list: lines keep no label. */ }
    }
    public JsonObject filters() throws Exception { return request("/filters", null); }
    public JsonObject ownProfile() throws Exception { return profile(request("/profile", null)); }
    public JsonObject updateProfile(String name, String bio, int revision) throws Exception {
        if (name == null || bio == null || name.codePointCount(0,name.length()) > 48
                || bio.codePointCount(0,bio.length()) > 500 || revision < 0) throw new IllegalArgumentException("invalid profile");
        var body = new JsonObject(); body.addProperty("display_name",name); body.addProperty("bio",bio); body.addProperty("revision",revision);
        return profile(request("/profile",body));
    }
    private JsonObject profile(JsonObject value) throws IOException {
        try {
            if (!community.equals(value.get("community").getAsString()) || !subject.equals(value.get("subject").getAsString())
                    || !value.get("account_name").getAsString().matches("[A-Za-z0-9_]{1,16}")
                    || !value.get("revision").toString().matches("[0-9]{1,10}")
                    || value.get("revision").getAsLong() > Integer.MAX_VALUE) throw new IllegalArgumentException();
            var accepted = new JsonObject();
            for (String key : List.of("community","subject","account_name","display_name","bio")) {
                var text = value.get(key);
                if (text == null || !text.isJsonPrimitive() || !text.getAsJsonPrimitive().isString()
                        || text.getAsString().codePointCount(0,text.getAsString().length()) > (key.equals("bio") ? 500 : key.equals("display_name") ? 48 : 128))
                    throw new IllegalArgumentException();
                accepted.addProperty(key,text.getAsString());
            }
            accepted.addProperty("revision",value.get("revision").getAsInt()); return accepted;
        } catch (RuntimeException invalid) { throw new IOException("invalid community profile"); }
    }
    public JsonObject setFilter(String origin, String mode) throws Exception {
        if (!List.of("session", "forever", "on").contains(mode)) throw new IllegalArgumentException("invalid filter mode");
        var body = new JsonObject(); body.addProperty("origin", identifier(origin)); body.addProperty("mode", mode);
        return request("/filters", body);
    }
    public void refreshView() throws Exception {
        if (!refreshLock.tryLock()) return;
        long session;
        synchronized (this) { session = sessionVersion; }
        try {
            refreshServerNames();
            var values = channels().getAsJsonArray("channels");
            if (values == null || values.size() > 64) throw new IOException("invalid channel directory");
            var next = new java.util.ArrayList<Channel>();
            var ids = new java.util.HashSet<String>();
            for (var value : values) {
                var item = value.getAsJsonObject();
                String id = identifier(item.get("id").getAsString()), name = item.get("name").getAsString();
                if (!ids.add(id) || name.isEmpty() || name.codePointCount(0, name.length()) > 128
                        || !item.get("publish").isJsonPrimitive() || !item.get("publish").getAsJsonPrimitive().isBoolean()
                        || !item.get("moderate").isJsonPrimitive() || !item.get("moderate").getAsJsonPrimitive().isBoolean())
                    throw new IOException("invalid channel directory");
                next.add(new Channel(id, name, item.get("publish").getAsBoolean(), item.get("moderate").getAsBoolean()));
            }
            sync();
            synchronized (this) {
                requireOpen();
                if (session != sessionVersion) throw new IOException("native connection changed during refresh");
                channelView = List.copyOf(next); viewUpdated = System.currentTimeMillis();
            }
        } catch (Exception unavailable) {
            synchronized (this) { if (session == sessionVersion) { channelView = List.of(); viewUpdated = 0; timeline.clear(); history.clear(); } }
            throw unavailable;
        } finally {
            refreshLock.unlock();
        }
    }
    public synchronized List<Channel> visibleChannels() { return viewReady() ? channelView : List.of(); }
    public synchronized boolean viewReady() { return ready() && viewUpdated > System.currentTimeMillis() - 10_000; }
    public synchronized long viewVersion() { return viewVersion; }
    public void sync() throws Exception {
        long session;
        synchronized (this) { requireOpen(); session = sessionVersion; }
        JsonObject feed = events(timeline.cursor(), timeline.generation());
        synchronized (this) {
            requireOpen();
            if (session != sessionVersion) throw new IOException("native connection changed during sync");
            try { timeline.apply(feed); history.feed(feed); viewVersion++; }
            catch (RuntimeException invalid) { timeline.clear(); history.clear(); channelView = List.of(); viewUpdated = 0; throw invalid; }
        }
    }
    public synchronized List<NativeTimeline.Message> messages(String channel) {
        return ready() ? timeline.messages(channel) : List.of();
    }
    public synchronized NativeTimeline.Message message(String id) {
        if (!ready()) return null;
        var live = timeline.message(id); var past = history.message(id);
        return live == null || (past != null && past.revision() > live.revision()) ? past : live;
    }
    public synchronized List<NativeTimeline.Message> viewMessages(String channel) {
        return viewReady() ? (history.active(channel) ? history.messages(channel) : timeline.messages(channel)) : List.of();
    }
    public synchronized boolean historyActive(String channel) { return viewReady() && history.active(channel); }
    public synchronized boolean canLoadEarlier(String channel) { return viewReady() && (!history.active(channel) || history.more(channel)); }
    public synchronized void leaveHistory() { history.clear(); }
    public void loadEarlier(String channel) throws Exception {
        long before;
        synchronized (this) {
            var shown = viewMessages(channel);
            before = shown.isEmpty() ? 0 : shown.getFirst().sequence();
        }
        loadHistory(channel, before);
    }
    public void focusMessage(String channel, String id) throws Exception {
        var message = timeline.decodeMessage(request("/messages/" + messageId(id), null));
        if (!message.id().equals(id) || !message.channel().equals(channel)) throw new IOException("reply belongs to another message or channel");
        if (message.sequence() >= 9_007_199_254_740_991L) throw new IOException("history position unavailable");
        loadHistory(channel, message.sequence() + 1);
    }
    private void loadHistory(String channel, long before) throws Exception {
        String generation, context;
        synchronized (this) {
            requireOpen();
            if (!viewReady() || channelView.stream().noneMatch(item -> item.id().equals(channel))) throw new IOException("history view unavailable");
            generation = timeline.generation(); context = connectionContext;
        }
        var page = request("/history?channel=" + URLEncoder.encode(identifier(channel), StandardCharsets.UTF_8)
            + "&before=" + before + "&generation=" + URLEncoder.encode(generation, StandardCharsets.UTF_8), null);
        synchronized (this) {
            requireOpen();
            if (!viewReady() || !context.equals(connectionContext) || !generation.equals(timeline.generation()))
                throw new IOException("history connection or permission view changed");
            history.page(page, channel, before, generation, timeline.cursor());
            viewVersion++;
        }
    }
    public JsonObject events(long cursor, String generation) throws Exception {
        if (cursor < 0 || generation == null || generation.length() > 256) throw new IllegalArgumentException("invalid cursor");
        return request("/events?cursor=" + cursor + "&generation=" + URLEncoder.encode(generation, StandardCharsets.UTF_8), null);
    }
    public JsonObject publish(String channel, String text, String nonce, String reply) throws Exception {
        JsonObject body = new JsonObject(); body.addProperty("channel", identifier(channel));
        body.addProperty("body", text); body.addProperty("nonce", identifier(nonce));
        if (reply != null) body.addProperty("reply_to", messageId(reply));
        return request("/messages", body);
    }
    public JsonObject edit(String message, String text, int revision, String nonce) throws Exception {
        JsonObject body = change(revision, nonce); body.addProperty("body", text);
        return request("/messages/" + messageId(message) + "/edit", body);
    }
    public JsonObject delete(String message, int revision, String nonce) throws Exception {
        return request("/messages/" + messageId(message) + "/delete", change(revision, nonce));
    }
    public JsonObject react(String message, String emoji, boolean active, String nonce) throws Exception {
        JsonObject body = new JsonObject(); body.addProperty("emoji", emoji); body.addProperty("active", active);
        body.addProperty("nonce", identifier(nonce));
        return request("/messages/" + messageId(message) + "/react", body);
    }
    private static JsonObject change(int revision, String nonce) {
        if (revision < 1) throw new IllegalArgumentException("invalid revision");
        JsonObject body = new JsonObject(); body.addProperty("revision", revision); body.addProperty("nonce", identifier(nonce));
        return body;
    }
    private JsonObject request(String path, JsonObject body) throws Exception {
        String bearer;
        long session;
        synchronized (this) { requireOpen(); if (!ready()) throw new IOException("native player session unavailable"); bearer = token; session = sessionVersion; }
        JsonObject result;
        try {
            result = transport.request(URI.create(hub + "/v2/chat" + path), bearer, body);
        } catch (Refused denied) {
            if (denied.status == 401) synchronized (this) {
                if (session == sessionVersion && bearer.equals(token)) {
                    sessionVersion++; token = ""; expires = 0; timeline.clear(); history.clear(); channelView = List.of(); viewUpdated = 0;
                }
            }
            throw denied;
        }
        synchronized (this) { requireOpen(); if (session != sessionVersion) throw new IOException("native response belongs to an old connection"); }
        return result;
    }
    private synchronized void requireOpen() throws IOException { if (closed) throw new IOException("native connection changed"); }
    @Override public synchronized void close() { closed = true; services = null; token = ""; connectionContext = ""; expires = 0; verified = false; timeline.clear(); history.clear(); channelView = List.of(); viewUpdated = 0; }
    private static String identifier(String value) {
        if (value == null || !value.matches("[A-Za-z0-9_.:-]{1,128}")) throw new IllegalArgumentException("invalid native identifier");
        return value;
    }
    private static String messageId(String value) {
        if (value == null || !value.matches("[A-Za-z0-9_-]{1,128}")) throw new IllegalArgumentException("invalid native message reference");
        return value;
    }
    private static JsonObject http(URI url, String token, JsonObject body) throws Exception {
        try { return NativeHttp.request(url, token, body); }
        catch (NativeHttp.Refused refused) { throw new Refused(refused.status); }
    }
}
