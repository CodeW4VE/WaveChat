package xyz.w4ve.wavemotes.server;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Single worker; network calls never run on the game thread. The game adapter
 * must recheck object identity/context and expiry immediately before display. */
public final class NativeRelay {
    public static final class JournalFailure extends IOException {
        JournalFailure(IOException cause) { super("native dispatch journal requires reconciliation", cause); }
    }
    public interface Transport {
        List<NativeTransport.Delivery> claim(Map<UUID,String> roster) throws Exception;
        List<UUID> validate(NativeTransport.Delivery delivery, Map<UUID,String> roster) throws Exception;
        void receipt(NativeTransport.Delivery delivery) throws Exception;
    }
    public interface Game {
        Map<UUID,String> roster() throws Exception;
        // Executed on the game thread, after off-thread durable reservations.
        void dispatch(NativeTransport.Delivery delivery, List<UUID> allowed) throws Exception;
    }
    private final Transport transport;
    private final Game game;
    private final NativeDispatchJournal journal;
    public NativeRelay(Transport transport, Game game, NativeDispatchJournal journal) {
        this.transport = transport; this.game = game; this.journal = journal;
    }
    public void tick() throws Exception {
        var roster = Map.copyOf(game.roster());
        if (roster.size() > 100) throw new IOException("native relay roster exceeds supported limit");
        if (roster.isEmpty()) return;
        for (var delivery : transport.claim(roster)) {
            var current = Map.copyOf(game.roster());
            var allowed = transport.validate(delivery, current);
            var reserved = new java.util.ArrayList<UUID>();
            for (UUID player : allowed) {
                String context = delivery.contexts().get(player);
                if (!delivery.players().contains(player) || context == null)
                    throw new IOException("native relay requires frozen connection contexts");
                if (delivery.expires() > System.currentTimeMillis()/1000 && context.equals(current.get(player))) {
                    try { if (journal.reserve(player, context, delivery.payload())) reserved.add(player); }
                    catch (IOException error) { throw new JournalFailure(error); }
                }
            }
            game.dispatch(delivery, List.copyOf(reserved));
            // Full original roster: each was shown or safely skipped (expiry,
            // reconnect, policy removal, or a durable previous reservation).
            transport.receipt(delivery);
        }
    }
}
