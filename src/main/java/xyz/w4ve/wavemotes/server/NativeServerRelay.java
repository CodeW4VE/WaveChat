package xyz.w4ve.wavemotes.server;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import xyz.w4ve.wavemotes.WaveMotes;

/** Opt-in plain-chat adapter. Full ID-aware client rendering is separate. */
public final class NativeServerRelay implements AutoCloseable {
    private final MinecraftServer server;
    private final NativeTransport transport;
    private final Thread worker;
    private volatile boolean closed;
    /** Publishing is rare and must never wait on the server thread; a flood is dropped, not queued. */
    private final java.util.concurrent.ThreadPoolExecutor outgoing = new java.util.concurrent.ThreadPoolExecutor(
            1, 1, 30, TimeUnit.SECONDS, new java.util.concurrent.ArrayBlockingQueue<>(256), task -> {
                Thread thread = new Thread(task, "wavechat-native-publish");
                thread.setDaemon(true);
                return thread;
            });
    private volatile long lastDrop;

    public NativeServerRelay(MinecraftServer server, IdentityBinding binding, Path journalPath) {
        this.server = server;
        transport = new NativeTransport(binding);
        worker = new Thread(() -> run(binding, journalPath), "wavechat-native-relay");
        worker.setDaemon(true);
        worker.start();
    }
    private <T> T onGame(Callable<T> action) throws Exception {
        var result = new CompletableFuture<T>();
        server.execute(() -> {
            if (closed || result.isDone()) { result.cancel(false); return; }
            try { result.complete(action.call()); }
            catch (Exception error) { result.completeExceptionally(error); }
        });
        try { return result.get(3, TimeUnit.SECONDS); }
        finally { result.cancel(false); }
    }
    private void run(IdentityBinding binding, Path path) {
        try (var journal = new NativeDispatchJournal(path, binding.hub(), binding.community(), binding.instance())) {
            var network = new NativeRelay.Transport() {
                public List<NativeTransport.Delivery> claim(Map<UUID,String> roster) throws Exception { return transport.claim(roster); }
                public List<UUID> validate(NativeTransport.Delivery delivery, Map<UUID,String> roster) throws Exception { return transport.validate(delivery, roster); }
                public void receipt(NativeTransport.Delivery delivery) throws Exception { transport.receipt(delivery); }
            };
            var game = new NativeRelay.Game() {
                public Map<UUID,String> roster() throws Exception {
                    return onGame(() -> {
                        var roster = new HashMap<UUID,String>();
                        for (var player : server.getPlayerList().getPlayers()) {
                            String context = ServerSide.connectionContext(player);
                            if (context.matches("[0-9a-f]{32}")) roster.put(player.getUUID(), context);
                        }
                        return Map.copyOf(roster);
                    });
                }
                public void dispatch(NativeTransport.Delivery delivery, List<UUID> allowed) throws Exception {
                    // On this worker, never the game thread: a server that
                    // joined a minute ago gets its name before its first line.
                    CommunityServers.ensure(delivery.payload().origin());
                    onGame(() -> {
                        Component line = plainLine(delivery, binding.instance());
                        for (UUID id : allowed) {
                            if (closed || delivery.expires() <= System.currentTimeMillis()/1000) break;
                            var player = server.getPlayerList().getPlayer(id);
                            if (player != null && java.util.Objects.equals(delivery.contexts().get(id), ServerSide.connectionContext(player))) {
                                if (ServerSide.nativeRendererReady(player)) {
                                    var envelope = new com.google.gson.JsonObject();
                                    envelope.addProperty("protocol", 2); envelope.addProperty("instance", binding.instance());
                                    envelope.addProperty("connection", delivery.contexts().get(id));
                                    envelope.addProperty("kind", delivery.kind()); envelope.add("message", delivery.payload().toJson());
                                    ServerPlayNetworking.send(player, new NativeDelivery(envelope.toString()));
                                } else if (line != null) player.sendSystemMessage(line);
                            }
                        }
                        return null;
                    });
                }
            };
            var relay = new NativeRelay(network, game, journal);
            long lastWarning = 0;
            while (!closed) {
                try { relay.tick(); }
                catch (NativeRelay.JournalFailure fatal) { throw fatal; }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); break; }
                catch (Exception unavailable) {
                    long now = System.nanoTime();
                    if (lastWarning == 0 || now - lastWarning > TimeUnit.SECONDS.toNanos(60)) {
                        WaveMotes.LOGGER.warn("[WaveChat] native relay is waiting for a valid hub response; no unvalidated audience is sent");
                        lastWarning = now;
                    }
                }
                if (!closed) Thread.sleep(1000);
            }
        } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
        catch (Exception blocked) {
            WaveMotes.LOGGER.error("[WaveChat] native relay stopped: preserve the dispatch journal; stop the companion and run NativeDispatchDoctor inspect. Never delete the journal or its .lock to recover");
        } finally { transport.close(); }
    }
    /**
     * What a player without the mod sees: a chat line saying which server it
     * came from, `[cmp] Alice: hi`. A vanilla chat cannot take a reaction back
     * or un-show a line, so reactions and deletions are not turned into extra
     * lines that would read as noise; an edit is shown as the new text.
     */
    private static Component plainLine(NativeTransport.Delivery delivery, String self) {
        NativeMessage message = delivery.payload();
        if (message.deleted() || delivery.kind().equals("reaction") || delivery.kind().equals("deleted")) return null;
        if (message.subject().startsWith("server:")) {
            // A server's own line, "[cmp] Alice joined cmp": no speaker to name.
            var tag = message.origin().equals(self) ? Component.empty() : CommunityServers.tag(message.origin());
            return tag.append(Component.literal(PlainSpoilers.hide(message.body())).withStyle(net.minecraft.ChatFormatting.WHITE));
        }
        // A reply or an edit made here comes back from the hub: no label.
        // MineWave's format, so nobody has to relearn it: "[smp] <Alice> hi",
        // the tag in the server's colour and the rest in white.
        var line = message.origin().equals(self) ? Component.empty() : CommunityServers.tag(message.origin());
        String text = "<" + message.name() + "> " + (delivery.kind().equals("edited") ? "(edited) " : "")
                + PlainSpoilers.hide(message.body());
        return line.append(Component.literal(text).withStyle(net.minecraft.ChatFormatting.WHITE));
    }
    /**
     * A public chat line said here, for the other servers of the community.
     * The hub is told this server already showed it, so it is not sent back.
     */
    public void publish(UUID player, String name, String connection, String channel, String text,
                        java.util.function.Consumer<String> published) {
        if (closed || text.isBlank() || text.length() > 8000) return;
        String nonce = UUID.randomUUID().toString().replace("-", "");
        submit(() -> {
            String id = transport.capture(player, name, connection, channel, text, nonce);
            if (!closed) server.execute(() -> published.accept(id));
        });
    }

    /** "Alice joined smp", "smp has started up": for the other servers and Discord. */
    public void system(String channel, String name, String text) {
        if (closed || text.isBlank() || text.length() > 1000) return;
        String nonce = UUID.randomUUID().toString().replace("-", "");
        submit(() -> transport.system(channel, name, text, nonce));
    }

    /** The same, waited for: the server is stopping and will not wait for a queue. */
    public void systemNow(String channel, String name, String text) {
        if (closed) return;
        try { transport.system(channel, name, text, UUID.randomUUID().toString().replace("-", "")); }
        catch (Exception unavailable) { warnDropped(); }
    }

    /** The player left: their "until you leave" choices go with them. */
    public void left(UUID player, String connection) {
        if (closed || connection == null || !connection.matches("[0-9a-f]{32}")) return;
        submit(() -> transport.left(player, connection));
    }

    private interface Call { void run() throws Exception; }

    private void submit(Call call) {
        try {
            outgoing.execute(() -> {
                try { call.run(); }
                catch (Exception unavailable) { warnDropped(); }
            });
        } catch (java.util.concurrent.RejectedExecutionException full) { warnDropped(); }
    }

    private void warnDropped() {
        long now = System.nanoTime();
        if (lastDrop == 0 || now - lastDrop > TimeUnit.SECONDS.toNanos(60)) {
            lastDrop = now;
            WaveMotes.LOGGER.warn("[WaveChat] the hub did not take a chat line or a leave; the other servers may miss it");
        }
    }

    @Override public void close() {
        closed = true;
        outgoing.shutdown();
        transport.close();
        worker.interrupt();
        // No join on the game thread: the worker may be waiting on that thread.
    }
    public boolean running() { return !closed && worker.isAlive(); }
    public MinecraftServer server() { return server; }
}
