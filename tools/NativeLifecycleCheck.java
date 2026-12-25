import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import xyz.w4ve.wavemotes.client.hub.NativeConnection;
import xyz.w4ve.wavemotes.client.hub.NativeLifecycle;

/** Real connection/cache implementation with an injected, explicitly fake
 * authority. Tests lifecycle isolation, not Mojang/HMAC/TLS or Minecraft GL. */
public final class NativeLifecycleCheck {
    private static final UUID GAME = UUID.fromString("466a0fbd-7b87-431c-ab58-c1887f577deb");
    private static final UUID ACCOUNT = UUID.randomUUID();
    private static String announcement(String community) {
        return "{\"protocol\":2,\"proof\":\"w4ve1\",\"community\":\"" + community
            + "\",\"instance\":\"smp\",\"hub\":\"https://qa.example.invalid\"}";
    }
    private static JsonObject object(String json) { return JsonParser.parseString(json).getAsJsonObject(); }
    private static void require(boolean ok, String reason) { if (!ok) throw new AssertionError(reason); }
    private static final class Fake implements NativeConnection.Transport {
        volatile boolean block;
        volatile String context = "a".repeat(32);
        JsonObject profile = object("{\"community\":\"alpha\",\"subject\":\"minecraft:" + GAME.toString().replace("-", "")
            + "\",\"account_name\":\"Alice\",\"display_name\":\"Alias\",\"bio\":\"About\",\"revision\":1}");
        final CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        public JsonObject request(URI url, String bearer, JsonObject body) throws Exception {
            String path = url.getPath();
            if (path.endsWith("/profile")) return profile.deepCopy();
            if (path.equals("/hello")) return object("{\"software\":\"wavechat-hub\",\"capabilities\":{\"native_chat\":true},"
                + "\"native_chat\":{\"community\":\"alpha\"},\"endpoints\":{\"chat\":\"/v2/chat\"}}");
            if (path.endsWith("/session")) {
                JsonObject answer = new JsonObject();
                answer.addProperty("token", "fixture_only_" + "a".repeat(32));
                answer.addProperty("community", "alpha"); answer.addProperty("origin", "smp");
                answer.addProperty("subject", "minecraft:" + GAME.toString().replace("-", ""));
                answer.addProperty("connection", context);
                answer.addProperty("expires", System.currentTimeMillis()/1000 + 120);
                return answer;
            }
            if (path.endsWith("/events")) {
                if (block) { entered.countDown(); if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("fixture timed out"); }
                return object("{\"generation\":\"view-one\",\"cursor\":1,\"reset\":true,\"events\":[],\"messages\":[{"
                    + "\"community\":\"alpha\",\"id\":\"m_" + "a".repeat(32) + "\",\"channel\":\"general\","
                    + "\"subject\":\"minecraft:" + GAME.toString().replace("-", "") + "\",\"name\":\"Fixture\",\"origin\":\"smp\","
                    + "\"body\":\"old private fixture\",\"reply_to\":null,\"sequence\":1,\"created_ms\":1000,\"revision\":1,\"deleted\":false,"
                    + "\"reactions\":{},\"own_reactions\":[]}]}");
            }
            throw new IOException("unexpected fixture request");
        }
    }
    private static void signIn(NativeConnection connection) throws Exception {
        connection.verify();
        exchange(connection, "a".repeat(32)); connection.sync();
        require(connection.viewVersion() > 0, "successful history sync did not advance projection view version");
        require(connection.ready() && connection.messages("general").size() == 1, "fixture session/cache not established");
    }
    private static void exchange(NativeConnection connection, String context) throws Exception {
        String claims = "{\"community\":\"alpha\",\"instance\":\"smp\",\"audience\":\"wavechat\",\"uuid\":\""
            + GAME.toString().replace("-", "") + "\",\"connection\":\"" + context + "\"}";
        String proof = "w4ve1." + Base64.getUrlEncoder().withoutPadding().encodeToString(claims.getBytes(StandardCharsets.UTF_8)) + ".fixture";
        connection.exchange(proof);
    }
    public static void main(String[] args) throws Exception {
        profileContract();
        sameObjectReconnect();
        Fake fake = new Fake();
        NativeLifecycle lifecycle = new NativeLifecycle((json, player) -> new NativeConnection(json, player, fake));
        Object network = new String("same-address"), player = new Object();
        NativeLifecycle.Lease first = lifecycle.announce(network, player, ACCOUNT, GAME, announcement("alpha"));
        signIn(first.nativeChat());
        require(lifecycle.observe(network, player, ACCOUNT, GAME) == first, "same player unnecessarily replaced its session");
        fake.block = true;
        var worker = Executors.newSingleThreadExecutor();
        try {
            var pending = worker.submit(() -> {
                try { first.nativeChat().sync(); throw new AssertionError("stale response populated a closed view"); }
                catch (IOException expected) { }
                catch (Exception failure) { throw new RuntimeException(failure); }
            });
            require(fake.entered.await(2, TimeUnit.SECONDS), "old request never entered the fixture");
            Object replacementPlayer = new Object();
            NativeLifecycle.Lease replacement = lifecycle.observe(network, replacementPlayer, ACCOUNT, GAME);
            require(replacement != first && lifecycle.owned(), "respawn lost native ownership");
            require(!first.matches(network, replacementPlayer, ACCOUNT, GAME), "old player callback still matches respawn");
            require(!first.nativeChat().ready() && first.nativeChat().messages("general").isEmpty(), "respawn retained old credential/cache");
            fake.release.countDown(); pending.get(3, TimeUnit.SECONDS);
            require(replacement.nativeChat().messages("general").isEmpty(), "old response entered new view");
            require(lifecycle.observe(null, null, ACCOUNT, null) == null && lifecycle.owned(), "Minecraft null player/connection enabled legacy ownership");
            NativeLifecycle.Lease resumed = lifecycle.observe(network, new Object(), ACCOUNT, GAME);
            require(resumed != replacement && !resumed.nativeChat().ready(), "dimension change reused player credentials");
            UUID anotherAccount = UUID.randomUUID();
            require(lifecycle.observe(network, new Object(), anotherAccount, GAME) == null && lifecycle.owned(), "account change enabled native/legacy reuse");
            try { lifecycle.announce(network, new Object(), anotherAccount, GAME, announcement("alpha")); throw new AssertionError("account changed without reconnect"); }
            catch (IllegalArgumentException expected) {}
            require(lifecycle.observe(network, new Object(), ACCOUNT, GAME) == null, "quarantine silently cleared");
            Object otherNetwork = new String("same-address");
            require(lifecycle.observe(otherNetwork, new Object(), ACCOUNT, GAME) == null && !lifecycle.owned(), "equal address crossed network identity");
            var beta = lifecycle.announce(otherNetwork, new Object(), ACCOUNT, GAME, announcement("beta"));
            require(!lifecycle.disconnected(network) && lifecycle.owned() && lifecycle.current() == beta, "old disconnect cleared the new connection");
            require(beta.nativeChat().community().equals("beta") && !beta.nativeChat().ready(), "new community retained old state");
            try { lifecycle.announce(otherNetwork, new Object(), ACCOUNT, GAME, "invalid-json"); throw new AssertionError("invalid discovery accepted"); }
            catch (RuntimeException expected) {}
            require(lifecycle.owned() && lifecycle.current() == null, "invalid discovery enabled legacy fallback");
            require(lifecycle.observe(otherNetwork, new Object(), ACCOUNT, GAME) == null, "invalid discovery recreated a session");
            require(lifecycle.disconnected(otherNetwork), "current disconnect was not accepted");
            require(!lifecycle.owned() && lifecycle.current() == null, "disconnect retained native ownership");
        } finally { fake.release.countDown(); worker.shutdownNow(); lifecycle.forget(); }
        System.out.println("native lifecycle: respawn/dimension, stale responses, account/network/community isolation and quarantine passed; no GL/online-auth claim");
    }
    private static void profileContract() throws Exception {
        Fake fake = new Fake();
        try (var connection = new NativeConnection(announcement("alpha"),GAME,fake)) {
            signIn(connection); fake.profile.addProperty("token","fixture-only-unexpected-field");
            require(!connection.ownProfile().has("token"), "profile exposed undeclared response fields");
            JsonObject valid = fake.profile.deepCopy();
            for (String malformed : new String[]{"true", "\"1\"", "-1", "2147483648"}) {
                fake.profile = valid.deepCopy(); fake.profile.add("revision",JsonParser.parseString(malformed));
                try { connection.ownProfile(); throw new AssertionError("invalid profile revision accepted"); }
                catch (IOException expected) {}
            }
            fake.profile = valid.deepCopy(); fake.profile.addProperty("account_name",true);
            try { connection.ownProfile(); throw new AssertionError("boolean account name accepted"); }
            catch (IOException expected) {}
            fake.profile = valid.deepCopy(); fake.profile.addProperty("subject","minecraft:" + "b".repeat(32));
            try { connection.ownProfile(); throw new AssertionError("other account profile accepted"); }
            catch (IOException expected) {}
            try { connection.updateProfile("x".repeat(49),"",0); throw new AssertionError("oversized profile update accepted"); }
            catch (IllegalArgumentException expected) {}
        }
    }
    private static void sameObjectReconnect() throws Exception {
        Fake fake = new Fake();
        try (var connection = new NativeConnection(announcement("alpha"), GAME, fake)) {
            signIn(connection); fake.block = true;
            var worker = Executors.newSingleThreadExecutor();
            try {
                var pending = worker.submit(() -> {
                    try { connection.sync(); throw new AssertionError("old-context response restored a reconnected view"); }
                    catch (IOException expected) {} catch (Exception error) { throw new RuntimeException(error); }
                });
                require(fake.entered.await(2,TimeUnit.SECONDS), "request never blocked");
                fake.context = "b".repeat(32); exchange(connection, fake.context);
                require(connection.ready() && connection.messages("general").isEmpty(), "reconnect retained cache");
                fake.release.countDown(); pending.get(3,TimeUnit.SECONDS);
                require(connection.ready() && connection.messages("general").isEmpty(), "late response contaminated the new context");
            } finally { fake.release.countDown(); worker.shutdownNow(); }
        }
    }
}
