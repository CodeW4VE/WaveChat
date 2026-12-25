import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import xyz.w4ve.wavemotes.client.hub.NativeConnection;
import xyz.w4ve.wavemotes.client.hub.NativeLifecycle;

/** Real connection discovery with two fake communities; no production network. */
public final class NativeServicesCheck {
    private static final UUID PLAYER = UUID.randomUUID();
    private static NativeConnection connection(String community, NativeConnection.Transport transport) {
        return new NativeConnection("{\"protocol\":2,\"proof\":\"w4ve1\",\"community\":\"" + community
            + "\",\"instance\":\"smp\",\"hub\":\"https://" + community + ".example.invalid/community\"}", PLAYER, transport);
    }
    private static JsonObject hello(String community, boolean nativeReady) {
        return JsonParser.parseString("{\"software\":\"wavechat-hub\",\"native_chat\":{\"community\":\"" + community
            + "\"},\"capabilities\":{\"native_chat\":" + nativeReady + ",\"music\":true,\"upload\":true,\"dm\":true,"
            + "\"media\":true,\"emotes\":true,\"invalid\":\"true\"},\"endpoints\":{\"chat\":\"/v2/chat\","
            + "\"music\":\"/v1/music\",\"music_files\":\"/v1/music/\",\"upload\":\"/v1/upload\","
            + "\"emotes\":\"/v1/emotes/manifest.json\",\"media\":\"/v1/media/\",\"client\":\"/dl/latest.json\"}}")
            .getAsJsonObject();
    }
    private static void require(boolean condition, String why) { if (!condition) throw new AssertionError(why); }
    public static void main(String[] args) throws Exception {
        lifecycleServices();
        try (var alpha = connection("alpha", (url, token, body) -> {
                require(token.isEmpty() && body == null, "discovery leaked credentials");
                require(url.toString().equals("https://alpha.example.invalid/community/hello"), "wrong advertised hub");
                return hello("alpha", true);
             }); var beta = connection("beta", (url, token, body) -> hello("beta", true))) {
            require(alpha.services() == null, "services enabled before verification");
            alpha.verify(); beta.verify();
            require(!alpha.ready() && !beta.ready(), "hello created a chat session");
            for (String capability : new String[]{"music", "upload", "dm", "media", "emotes"})
                require(alpha.services().can(capability), "native chat disabled " + capability);
            for (String endpoint : new String[]{"music", "music_files", "upload", "media", "emotes", "client"}) {
                require(alpha.services().endpoint(endpoint).startsWith("https://alpha.example.invalid/community/"), "alpha service crossed community");
                require(beta.services().endpoint(endpoint).startsWith("https://beta.example.invalid/community/"), "beta service crossed community");
            }
            require(!alpha.services().can("invalid"), "string capability accepted as boolean");
            require(alpha.services().endpoint("absent") == null, "missing service got a fallback");
            alpha.close(); require(alpha.services() == null && beta.services() != null, "closed connection retained services");
        }
        try (var offline = connection("alpha", (url, token, body) -> hello("alpha", false))) {
            try { offline.verify(); throw new AssertionError("unavailable native chat accepted"); }
            catch (IOException expected) {}
            require(offline.services() != null && offline.services().can("music") && offline.services().can("dm"),
                "native authority outage disabled independent community services");
            require(!offline.ready(), "outage enabled native chat");
        }
        try (var wrong = connection("alpha", (url, token, body) -> hello("beta", true))) {
            try { wrong.verify(); throw new AssertionError("another community accepted"); }
            catch (IOException expected) {}
            require(wrong.services() == null, "mismatched hello enabled services");
        }
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        var late = connection("alpha", (url, token, body) -> {
            entered.countDown(); require(release.await(3, TimeUnit.SECONDS), "fixture timeout"); return hello("alpha", true);
        });
        try (var worker = Executors.newSingleThreadExecutor()) {
            var pending = worker.submit(() -> { try { late.verify(); throw new AssertionError("closed discovery accepted"); }
                catch (IOException expected) {} catch (Exception error) { throw new RuntimeException(error); } });
            require(entered.await(2, TimeUnit.SECONDS), "fixture did not start");
            late.close(); release.countDown(); pending.get(3, TimeUnit.SECONDS);
            require(late.services() == null, "late hello restored a disconnected community");
        } finally { release.countDown(); late.close(); }
        System.out.println("PASS: community hello routes all six legacy endpoints independently of native sessions; outage, mismatch, close and late-response isolation");
    }
    private static void lifecycleServices() throws Exception {
        var lifecycle = new NativeLifecycle((json, player) -> connection("alpha", (url, token, body) -> hello("alpha", true)));
        Object network = new Object(), player = new Object(); UUID account = UUID.randomUUID();
        var first = lifecycle.announce(network, player, account, PLAYER, "fixture");
        first.nativeChat().verify(); lifecycle.acceptServices(first);
        var services = lifecycle.services(network, player, account, PLAYER);
        require(services != null, "verified service metadata not attached to network");
        require(lifecycle.observe(null, null, account, null) == null, "player credentials survived null-player transition");
        require(lifecycle.services(null, null, account, null) == services, "dimension/respawn gap stopped independent services");
        Object replacement = new Object();
        var next = lifecycle.observe(network, replacement, account, PLAYER);
        require(next != first && next.nativeChat().services() == null, "new player reused old session state");
        require(lifecycle.services(network, replacement, account, PLAYER) == services, "respawn lost network service metadata");
        lifecycle.acceptServices(first);
        require(lifecycle.services(new Object(), replacement, account, PLAYER) == null, "metadata crossed network identity");
        require(lifecycle.services(network, replacement, UUID.randomUUID(), PLAYER) == null, "metadata crossed account");
        lifecycle.disconnected(network);
        require(lifecycle.services(network, replacement, account, PLAYER) == null, "disconnect retained services");
    }
}
