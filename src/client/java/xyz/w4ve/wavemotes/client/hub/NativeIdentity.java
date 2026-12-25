package xyz.w4ve.wavemotes.client.hub;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.server.IdentityAnnouncement;
import xyz.w4ve.wavemotes.server.IdentityGrant;
import xyz.w4ve.wavemotes.server.IdentityRequest;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;
import xyz.w4ve.wavemotes.client.chat.NativeChatScreen;
import xyz.w4ve.wavemotes.client.chat.NativeChatProjection;
import xyz.w4ve.wavemotes.server.NativeReady;
import xyz.w4ve.wavemotes.server.NativeDelivery;
import xyz.w4ve.wavemotes.server.NativeEnvelope;
import com.google.gson.JsonParser;

/** Fabric handshake lifecycle. Credentials never go through legacy upload caches. */
public final class NativeIdentity implements ClientModInitializer {
    private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(4), task -> { Thread thread = new Thread(task, "wavechat-native-identity"); thread.setDaemon(true); return thread; });
    private static volatile State active;
    private static final NativeLifecycle OWNER = new NativeLifecycle();
    private static final class State {
        final NativeConnection nativeChat;
        final NativeLifecycle.Lease lease;
        boolean verified, verifying, pending, syncing;
        long nextRequest, deadline, nextVerify, nextSync, nextReady;
        long acknowledgedUntil;
        String acknowledgedContext = "";
        State(NativeLifecycle.Lease lease) {
            this.lease = lease; nativeChat = lease.nativeChat();
        }
        boolean matches(Minecraft client) {
            return OWNER.current() == lease && client.player != null
                && lease.matches(client.getConnection(), client.player, client.getUser().getProfileId(), client.player.getUUID());
        }
    }

    @Override public void onInitializeClient() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) -> dispatcher.register(
            literal("w4vechat").executes(context -> {
                Minecraft client = Minecraft.getInstance();
                xyz.w4ve.wavemotes.client.WaveMotesClient.nextTick(() -> client.setScreen(new NativeChatScreen()));
                return 1;
            })));
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            forget(); OWNER.joined(handler);
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            if (OWNER.disconnected(handler)) { active = null; WORKER.getQueue().clear(); NativeChatProjection.clear(); }
        });
        ClientPlayNetworking.registerGlobalReceiver(NativeDelivery.TYPE, (payload, context) -> {
            Object sender = context.player();
            context.client().execute(() -> {
                State state = active;
                if (state == null || context.client().player != sender || !state.matches(context.client()) || !state.nativeChat.viewReady()) return;
                try {
                    var envelope = NativeEnvelope.parse(JsonParser.parseString(payload.json()).getAsJsonObject(),
                        state.nativeChat.community(), state.nativeChat.instance(), state.nativeChat.connectionContext());
                    NativeChatProjection.accept(state.nativeChat, envelope.message());
                } catch (RuntimeException invalid) { /* Drop malformed or stale packets without logging content. */ }
            });
        });
        ClientPlayNetworking.registerGlobalReceiver(xyz.w4ve.wavemotes.server.NativeLine.TYPE, (payload, context) -> {
            Object sender = context.player();
            context.client().execute(() -> {
                State state = active;
                if (state == null || context.client().player != sender || !state.matches(context.client())) return;
                try {
                    var line = JsonParser.parseString(payload.json()).getAsJsonObject();
                    var who = java.util.UUID.fromString(line.get("sender").getAsString());
                    long seq = line.get("seq").getAsLong();
                    String id = line.get("id").getAsString();
                    if (id.isEmpty()) { xyz.w4ve.wavemotes.client.chat.NativeLineTracker.mark(who, seq); return; }
                    if (!id.matches("[A-Za-z0-9_.:-]{1,128}")) return;
                    var gui = xyz.w4ve.wavemotes.client.chat.NativeLineTracker.take(who, seq);
                    if (gui != null) NativeChatProjection.adopt(state.nativeChat, id, gui);
                } catch (RuntimeException invalid) { /* Drop malformed packets without logging content. */ }
            });
        });
        ClientPlayNetworking.registerGlobalReceiver(NativeReady.TYPE, (payload, context) -> {
            Object sender = context.player();
            context.client().execute(() -> {
                State state = active;
                if (state == null || context.client().player != sender || !state.matches(context.client())) return;
                if (state.nativeChat.viewReady() && payload.connection().matches("[0-9a-f]{32}")
                        && payload.connection().equals(state.nativeChat.connectionContext())) {
                    state.acknowledgedContext = payload.connection();
                    state.acknowledgedUntil = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                } else { state.acknowledgedContext = ""; state.acknowledgedUntil = 0; }
            });
        });
        ClientPlayNetworking.registerGlobalReceiver(IdentityAnnouncement.TYPE, (payload, context) -> {
            Object sender = context.player();
            context.client().execute(() -> {
                Minecraft client = context.client();
                if (client.player == null || client.player != sender || client.getConnection() == null) return;
                active = null;
                NativeChatProjection.clear();
                WORKER.getQueue().clear();
                final State state;
                try {
                    state = new State(OWNER.announce(client.getConnection(), client.player,
                        client.getUser().getProfileId(), client.player.getUUID(), payload.json()));
                } catch (RuntimeException invalid) {
                    WaveMotes.LOGGER.info("[WaveChat] native discovery was rejected"); return;
                }
                active = state;
                verify(client, state);
            });
        });
        ClientPlayNetworking.registerGlobalReceiver(IdentityGrant.TYPE, (payload, context) -> {
            Object sender = context.player();
            context.client().execute(() -> {
                Minecraft client = context.client(); State state = active;
                if (state == null || !state.pending || client.player != sender || !state.matches(client)) return;
                state.pending = false;
                state.nextRequest = System.currentTimeMillis() + 30_000;
                if (payload.proof().isEmpty()) return;
                submit(() -> {
                    try { state.nativeChat.exchange(payload.proof()); }
                    catch (Exception unavailable) { WaveMotes.LOGGER.info("[WaveChat] native player session is unavailable"); }
                });
            });
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            NativeLifecycle.Lease observed = OWNER.observe(client.getConnection(), client.player,
                client.getUser().getProfileId(), client.player == null ? null : client.player.getUUID());
            if (observed == null) {
                if (active != null) { active = null; WORKER.getQueue().clear(); }
                NativeChatProjection.clear();
                return;
            }
            State state = active;
            if (state == null || state.lease != observed) {
                active = state = new State(observed);
                WORKER.getQueue().clear();
            }
            final State expected = state;
            NativeChatProjection.synchronize(state.nativeChat);
            if (System.currentTimeMillis() >= state.nextReady && ClientPlayNetworking.canSend(NativeReady.TYPE)) {
                state.nextReady = System.currentTimeMillis() + 2000;
                ClientPlayNetworking.send(new NativeReady(state.nativeChat.viewReady() ? state.nativeChat.connectionContext() : ""));
            }
            if (!state.verified && !state.verifying && System.currentTimeMillis() >= state.nextVerify) verify(client, state);
            if (state.pending && System.currentTimeMillis() > state.deadline) state.pending = false;
            if (state.verified && state.nativeChat.needsRefresh()) request(client, state);
            if (state.nativeChat.ready() && !state.syncing && System.currentTimeMillis() >= state.nextSync) {
                state.syncing = true; state.nextSync = System.currentTimeMillis() + 3000;
                if (!submit(() -> {
                    try { expected.nativeChat.refreshView(); }
                    catch (Exception unavailable) { /* View clears on failure; no raw credential-bearing diagnostics. */ }
                    finally { client.execute(() -> { if (active == expected) expected.syncing = false; }); }
                })) expected.syncing = false;
            }
        });
    }

    private static void verify(Minecraft client, State state) {
        state.verifying = true; state.nextVerify = System.currentTimeMillis() + 30_000;
        if (!submit(() -> {
            try {
                state.nativeChat.verify();
                client.execute(() -> {
                    if (active == state && state.matches(client)) { state.verified = true; request(client, state); }
                });
            } catch (Exception unavailable) {
                // A parser/network error may include a credential. No raw exception logging.
                WaveMotes.LOGGER.info("[WaveChat] native chat discovery is unavailable");
            } finally {
                client.execute(() -> {
                    if (active == state && state.matches(client)) {
                        state.verifying = false;
                        OWNER.acceptServices(state.lease);
                        Hubs.servicesChanged();
                    }
                });
            }
        })) state.verifying = false;
    }

    private static void request(Minecraft client, State state) {
        long now = System.currentTimeMillis();
        if (active != state || !state.matches(client) || state.pending || now < state.nextRequest
                || !ClientPlayNetworking.canSend(IdentityRequest.TYPE)) return;
        state.pending = true; state.deadline = now + 3000; state.nextRequest = now + 5000;
        ClientPlayNetworking.send(new IdentityRequest());
    }
    private static boolean submit(Runnable task) {
        try { WORKER.execute(task); return true; }
        catch (java.util.concurrent.RejectedExecutionException busy) { return false; }
    }
    public static NativeConnection connection() {
        State state = active;
        return state != null && state.matches(Minecraft.getInstance()) && state.nativeChat.ready() ? state.nativeChat : null;
    }
    public static boolean announced() { return OWNER.owned(); }
    public static Hub services() {
        var client = Minecraft.getInstance();
        return OWNER.services(client.getConnection(), client.player, client.getUser().getProfileId(),
            client.player == null ? null : client.player.getUUID());
    }
    public static boolean rendererReady() {
        State state = active;
        return state != null && state.matches(Minecraft.getInstance()) && state.nativeChat.viewReady()
            && state.acknowledgedUntil > System.nanoTime()
            && state.acknowledgedContext.equals(state.nativeChat.connectionContext());
    }
    public static void forget() {
        active = null;
        OWNER.forget();
        WORKER.getQueue().clear();
        NativeChatProjection.clear();
    }
}
