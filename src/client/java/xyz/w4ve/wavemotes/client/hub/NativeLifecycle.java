package xyz.w4ve.wavemotes.client.hub;

import java.util.Objects;
import java.util.UUID;
import java.util.function.BiFunction;

/** Native ownership follows the network connection, while credentials and
 * cached views follow one player object. No Minecraft/GL dependencies. */
public final class NativeLifecycle {
    public record Lease(NativeConnection nativeChat, Object network, Object player, UUID account, UUID gameAccount) {
        public boolean matches(Object currentNetwork, Object currentPlayer, UUID currentAccount, UUID currentGameAccount) {
            return network == currentNetwork && player == currentPlayer && account.equals(currentAccount)
                && gameAccount.equals(currentGameAccount);
        }
    }
    private record Owner(Object network, UUID account, UUID gameAccount, String announcement) {}
    private final BiFunction<String,UUID,NativeConnection> connections;
    private Owner owner;
    private Lease active;
    private Object joinedNetwork;
    private boolean quarantined;
    private Hub services;

    public NativeLifecycle() { this(NativeConnection::new); }
    public NativeLifecycle(BiFunction<String,UUID,NativeConnection> connections) {
        this.connections = Objects.requireNonNull(connections);
    }
    public synchronized boolean owned() { return owner != null; }
    public synchronized Lease current() { return active; }
    private void closeLease() {
        Lease previous = active; active = null;
        if (previous != null) previous.nativeChat().close();
    }
    public synchronized void forget() { closeLease(); owner = null; services = null; quarantined = false; joinedNetwork = null; }
    public synchronized void joined(Object network) { forget(); joinedNetwork = Objects.requireNonNull(network); }
    public synchronized boolean disconnected(Object network) {
        if (joinedNetwork != network) return false;
        forget(); return true;
    }

    public synchronized Lease announce(Object network, Object player, UUID account, UUID gameAccount, String announcement) {
        Objects.requireNonNull(network); Objects.requireNonNull(player);
        Objects.requireNonNull(account); Objects.requireNonNull(gameAccount);
        if (owner != null && owner.network() == network
                && (!owner.account().equals(account) || !owner.gameAccount().equals(gameAccount))) {
            closeLease(); quarantined = true;
            throw new IllegalArgumentException("native account change requires a new network connection");
        }
        closeLease();
        services = null;
        // Latch ownership even when discovery is malformed: it must never
        // reactivate legacy endpoints on this same network connection.
        owner = new Owner(network, account, gameAccount, announcement);
        joinedNetwork = network;
        quarantined = true;
        active = new Lease(connections.apply(announcement, gameAccount), network, player, account, gameAccount);
        quarantined = false;
        return active;
    }

    /** Public service metadata follows the network/community, while player
     * credentials and private views are still discarded on every respawn. */
    public synchronized void acceptServices(Lease lease) {
        if (active == lease && !quarantined && lease.nativeChat().services() != null)
            services = lease.nativeChat().services();
    }
    public synchronized Hub services(Object network, Object player, UUID account, UUID gameAccount) {
        if (network == null && player == null) network = joinedNetwork;
        return owner != null && !quarantined && owner.network() == network && owner.account().equals(account)
            && (player == null || owner.gameAccount().equals(gameAccount)) ? services : null;
    }

    public synchronized Lease observe(Object network, Object player, UUID account, UUID gameAccount) {
        // Minecraft.getConnection() itself returns null when player is null.
        // The play-connection lifecycle is the independent source of liveness.
        if (network == null && player == null) network = joinedNetwork;
        if (owner == null) return null;
        if (owner.network() != network) { forget(); return null; }
        if (!owner.account().equals(account) || (player != null && !owner.gameAccount().equals(gameAccount))) {
            closeLease(); quarantined = true; return null;
        }
        if (player == null) { closeLease(); return null; }
        if (quarantined) return null;
        if (active == null || !active.matches(network, player, account, gameAccount)) {
            closeLease();
            quarantined = true;
            active = new Lease(connections.apply(owner.announcement(), gameAccount), network, player, account, gameAccount);
            quarantined = false;
        }
        return active;
    }
}
