import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import xyz.w4ve.wavemotes.server.*;

/** Failure-window/context tests against the real durable journal and relay. */
public final class NativeRelayCheck {
    private static final UUID PLAYER = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final String CONTEXT = "a".repeat(32), NEW_CONTEXT = "b".repeat(32);
    private static NativeMessage message(int revision, String body) {
        return new NativeMessage("qa", "m_" + "c".repeat(32), "general", "minecraft:" + "d".repeat(32),
            "Fixture", "source", body, "", 1, 1000, revision, false, Map.of(), new NativeProvenance("native", "", "", "", ""));
    }
    private static NativeTransport.Delivery delivery(long id, NativeMessage payload) {
        return new NativeTransport.Delivery(id, "e".repeat(32), System.currentTimeMillis()/1000 + 30,
            List.of(PLAYER), "created", payload, Map.of(PLAYER, CONTEXT));
    }
    private static void require(boolean ok, String reason) { if (!ok) throw new AssertionError(reason); }
    private static void refused(Checked action) throws Exception {
        try { action.run(); throw new AssertionError("invalid journal state accepted"); }
        catch (java.io.IOException | java.nio.channels.OverlappingFileLockException expected) {}
    }
    interface Checked { void run() throws Exception; }
    private static final class Network implements NativeRelay.Transport {
        NativeTransport.Delivery value = delivery(1, message(1, "fixture"));
        boolean failReceipt, deny;
        int receipts;
        public List<NativeTransport.Delivery> claim(Map<UUID,String> roster) { return List.of(value); }
        public List<UUID> validate(NativeTransport.Delivery d, Map<UUID,String> roster) { return deny ? List.of() : List.of(PLAYER); }
        public void receipt(NativeTransport.Delivery d) throws Exception {
            if (failReceipt) throw new java.io.IOException("receipt lost");
            receipts++;
        }
    }
    private static final class Game implements NativeRelay.Game {
        Map<UUID,String> roster = Map.of(PLAYER, CONTEXT);
        boolean disconnectAtDispatch, failDispatch;
        int shown;
        public Map<UUID,String> roster() { return roster; }
        public void dispatch(NativeTransport.Delivery d, List<UUID> allowed) throws Exception {
            if (disconnectAtDispatch) roster = Map.of(PLAYER, NEW_CONTEXT);
            if (failDispatch) throw new java.io.IOException("game stopped before display");
            for (UUID id : allowed)
                if (d.expires() > System.currentTimeMillis()/1000 && d.contexts().get(id).equals(roster.get(id))) shown++;
        }
    }
    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]), file = root.resolve("journal.log");
        try (var journal = new NativeDispatchJournal(file, "https://qa.invalid", "qa", "smp")) {
            refused(() -> { try (var duplicate = new NativeDispatchJournal(file, "https://qa.invalid", "qa", "smp")) {} });
            require(journal.reserve(PLAYER, CONTEXT, message(1, "private fixture")), "first reservation lost");
            require(!journal.reserve(PLAYER, CONTEXT, message(1, "private fixture")), "duplicate reservation");
            refused(() -> journal.reserve(PLAYER, CONTEXT, message(1, "conflicting")));
            require(journal.reserve(PLAYER, CONTEXT, message(3, "latest")), "new revision lost");
            require(!journal.reserve(PLAYER, CONTEXT, message(2, "stale")), "older revision resurrected");
            require(journal.reserve(PLAYER, NEW_CONTEXT, message(1, "private fixture")), "new context incorrectly deduplicated");
        }
        require(!Files.readString(file).contains("private fixture"), "body persisted to dispatch journal");
        try (var journal = new NativeDispatchJournal(file, "https://qa.invalid", "qa", "smp")) {
            require(!journal.reserve(PLAYER, CONTEXT, message(3, "latest")), "restart replayed reserved message");
        }
        try (var journal = new NativeDispatchJournal(file, "https://other.invalid", "qa", "smp")) {
            require(journal.reserve(PLAYER, CONTEXT, message(3, "latest")), "hub replacement collided");
        }
        var network = new Network(); var game = new Game();
        try (var journal = new NativeDispatchJournal(root.resolve("relay.log"), "https://qa.invalid", "qa", "smp")) {
            var relay = new NativeRelay(network, game, journal);
            network.failReceipt = true;
            refused(relay::tick);
            require(game.shown == 1, "initial dispatch not shown");
            network.failReceipt = false;
            // New delivery ID / lease, same canonical revision: no replay.
            network.value = delivery(999, message(1, "fixture"));
            relay.tick(); require(game.shown == 1 && network.receipts == 1, "receipt retry duplicated display");
            network.value = delivery(1000, message(2, "changed")); network.deny = true;
            relay.tick(); require(game.shown == 1 && network.receipts == 2, "denied recipient displayed or not settled");
            network.deny = false; game.disconnectAtDispatch = true;
            relay.tick(); require(game.shown == 1, "reconnected recipient saw old connection delivery");
            game.disconnectAtDispatch = false; game.roster = Map.of(PLAYER, CONTEXT);
            relay.tick(); require(game.shown == 1, "ambiguous reservation replayed");
            network.value = delivery(1001, message(3, "next")); game.failDispatch = true;
            refused(relay::tick); game.failDispatch = false;
            relay.tick(); require(game.shown == 1, "failed display reservation replayed");
            network.value = delivery(1002, message(4, "final"));
            relay.tick(); require(game.shown == 2, "future revision blocked by earlier ambiguity");
        }
        Path corrupt = root.resolve("corrupt.log"); Files.writeString(corrupt, "torn");
        refused(() -> { try (var journal = new NativeDispatchJournal(corrupt, "https://qa.invalid", "qa", "smp")) {} });
        require(Files.readString(corrupt).equals("torn"), "corrupt evidence changed");
        Path quota = root.resolve("quota.log");
        try (var channel = java.nio.channels.FileChannel.open(quota, StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
            channel.position(32L * 1024 * 1024); channel.write(java.nio.ByteBuffer.wrap(new byte[]{10}));
        }
        refused(() -> { try (var journal = new NativeDispatchJournal(quota, "https://qa.invalid", "qa", "smp")) {} });
        System.out.println("native relay: durable restart/retry dedup, monotonic revisions, conflict/corruption/lock/quota refusal, policy/reconnect skips and ambiguous display window passed; no game/GL claim");
    }
}
