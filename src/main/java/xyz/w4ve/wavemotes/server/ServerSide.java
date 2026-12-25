package xyz.w4ve.wavemotes.server;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageDecoratorEvent;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import xyz.w4ve.wavemotes.WaveMotes;

/**
 * What the same jar does when it is dropped into a server instead of a client.
 *
 * <p>One jar rather than two is not tidiness, it is the difference between
 * "download WaveChat" and "download WaveChat, and also this other thing, and
 * work out which of them goes where". Everything here is optional and silent
 * by default: a server that installs this and changes nothing behaves exactly
 * like a server without it.
 *
 * <p>It does two things, and it is worth being clear about which is which.
 *
 * <ul>
 * <li><b>It says where this server's WaveChat is</b>, so the clients that have
 *     the mod stop needing a DNS record or a command. This is the reason to
 *     install it.</li>
 * <li><b>Optionally, it turns {@code :shortcode:} into the emote for
 *     everybody</b>, including players with no mod, by rewriting the message
 *     as it passes through. Off by default, because without the emote font
 *     those players would see an empty square instead of a picture.</li>
 * <li><b>If it has a signing secret, it vouches for its own players</b> when
 *     they upload, so the hub stops having to ask Mojang who they are and
 *     stops needing a copy of the whitelist. See {@link UploadToken}.</li>
 * </ul>
 */
public final class ServerSide {

	private ServerSide() {}

	private static ServerConfig config;
	private static Path configDir;
	private static IdentityBinding identity;
	private static NativeServerRelay nativeRelay;
	private record ReadyClient(Object player, String connection, long until) {}
	private static final Map<UUID, ReadyClient> nativeClients = new ConcurrentHashMap<>();
	public static boolean nativeRendererReady(net.minecraft.server.level.ServerPlayer player) {
		var ready = nativeClients.get(player.getUUID());
		return ready != null && ready.player() == player && ready.until() > System.nanoTime()
			&& ready.connection().equals(connectionContext(player))
			&& ServerPlayNetworking.canSend(player, NativeDelivery.TYPE);
	}
	private static final Map<UUID, Long> lastIdentityAsked = new ConcurrentHashMap<>();
	private record ConnectionContext(Object player, String id) {}
	private static final Map<UUID, ConnectionContext> connectionContexts = new ConcurrentHashMap<>();
	public static String connectionContext(net.minecraft.server.level.ServerPlayer player) {
		String shared = PlatformConnections.current(player);
		if (shared != null) return shared;
		var context = connectionContexts.get(player.getUUID());
		return context != null && context.player() == player ? context.id() : "";
	}

	/**
	 * When each player last asked to be vouched for.
	 *
	 * <p>Signing is cheap, but "cheap" times "as fast as a client can send
	 * packets" is still a way to make a server busy, and every note handed out
	 * is a note that exists. One every couple of seconds is far more than
	 * uploading a screenshot needs.
	 */
	private static final Map<UUID, Long> lastAsked = new ConcurrentHashMap<>();

	private static final long MIN_GAP_MILLIS = 2000L;

	private static final Map<UUID, java.util.concurrent.atomic.AtomicLong> lineSeq = new ConcurrentHashMap<>();

	/** The channel this server's own lines go to, or "" when it sends nothing. */
	private static String announceChannel() {
		return config == null || identity == null ? "" : config.nativeCaptureChannel(identity.defaultChannel());
	}

	/** `format` has one %s, the server's name: "smp has started up". */
	private static void announce(net.minecraft.server.MinecraftServer server, String format, boolean wait) {
		var relay = nativeRelay;
		String channel = announceChannel();
		if (relay == null || channel.isEmpty()) return;
		String name = CommunityServers.name(identity.instance());
		if (wait) relay.systemNow(channel, name, String.format(format, name));
		else relay.system(channel, name, String.format(format, name));
	}

	private static void announcePlayer(String format) {
		announce(null, format, false);
	}

	private static void tellNativePlayers(net.minecraft.server.MinecraftServer server, NativeLine line) {
		if (server == null) return;
		// Every player with the mod, not only the ones whose native view is
		// up this very second: a view that is being refreshed must not lose
		// its line for good. A mark names a public line the player is already
		// looking at, and the client adopts it only if its own view has it.
		for (var player : server.getPlayerList().getPlayers()) {
			if (ServerPlayNetworking.canSend(player, NativeLine.TYPE))
				ServerPlayNetworking.send(player, line);
		}
	}

	public static ServerConfig config() {
		return config;
	}

	/** This server's W4VE pairing, or null when it has none (see AccountLinkCommands). */
	public static IdentityBinding identityBinding() {
		return identity;
	}

	public static void init() {
		HubAnnouncement.register();
		TokenRequest.register();
		TokenGrant.register();
		IdentityRequest.register();
		IdentityGrant.register();
		IdentityAnnouncement.register();
		NativeReady.register();
		NativeDelivery.register();
		NativeLine.register();
		// /link and /unlink exist on every server with this jar; without a W4VE
		// pairing they answer that linking is not set up, rather than vanishing.
		AccountLinkCommands.register();
		// /chat <server> off|forever|on, the per-player choice of which other
		// servers' chat shows up here.
		ChatFilterCommands.register();
		ServerPlayNetworking.registerGlobalReceiver(NativeReady.TYPE, (payload, context) -> context.server().execute(() -> {
			var player = context.player();
			boolean accepted = nativeRelay != null && nativeRelay.running() && payload.connection().matches("[0-9a-f]{32}") && payload.connection().equals(connectionContext(player));
			if (accepted)
				nativeClients.put(player.getUUID(), new ReadyClient(player, payload.connection(), System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5)));
			else nativeClients.computeIfPresent(player.getUUID(), (id, ready) -> ready.player() == player ? null : ready);
			if (ServerPlayNetworking.canSend(player, NativeReady.TYPE))
				ServerPlayNetworking.send(player, new NativeReady(accepted ? payload.connection() : ""));
		}));
		ServerPlayNetworking.registerGlobalReceiver(IdentityRequest.TYPE,
				(payload, context) -> context.server().execute(() -> identify(context)));

		// Answered on the network thread's behalf but executed on the server
		// thread, because that is where the player object is safe to read.
		ServerPlayNetworking.registerGlobalReceiver(TokenRequest.TYPE,
				(payload, context) -> context.server().execute(() -> vouchFor(context)));

		ServerLifecycleEvents.SERVER_STARTING.register(server -> {
			if (nativeRelay != null) { nativeRelay.close(); nativeRelay = null; }
			configDir = FabricLoader.getInstance().getConfigDir().resolve("wavechat");
			config = ServerConfig.load(configDir);
			identity = null;
			CommunityServers.forget();
			lastIdentityAsked.clear();
			connectionContexts.clear();
			nativeClients.clear();
			try {
				identity = IdentityBinding.load(configDir);
				if (identity != null) WaveMotes.LOGGER.info("[WaveChat] W4VE native identity pairing loaded");
			} catch (Exception invalid) {
				// Parser messages can contain input. Do not log credentials or JSON.
				WaveMotes.LOGGER.warn("[WaveChat] W4VE identity pairing is invalid; run w4ve configure wavechat-server");
			}
			UploadToken.forget();
			if (UploadToken.secret(configDir) == null) {
				if (identity != null) WaveMotes.LOGGER.info("[WaveChat] native identity is ready; legacy upload signing is configured separately");
				else WaveMotes.LOGGER.info("[WaveChat] no upload secret, so clients will "
						+ "prove who they are to the hub the old way (via Mojang). "
						+ "See config/wavechat/upload-secret.txt");
			}
			if (config.checkReplies()) {
				ReplyGuard.forgetAll();
				WaveMotes.LOGGER.info("[WaveChat] quoted replies will be checked "
						+ "against what was actually said");
			}
			if (config.expandShortcodes()) {
				ServerEmotes.load(configDir.resolve("server-emotes.json"));
				WaveMotes.LOGGER.info("[WaveChat] :shortcodes: will be expanded for "
						+ "everyone, up to {} per message. They need the emote font "
						+ "(a resource pack) or they will see empty squares.",
						config.maxEmotes());
			}
			if (identity != null) {
				WaveMotes.LOGGER.info("[WaveChat] native hub discovery is ready for compatible players");
			} else if (!config.hub().isEmpty()) {
				WaveMotes.LOGGER.info("[WaveChat] telling clients our WaveChat is at {}",
						config.hub());
			} else {
				WaveMotes.LOGGER.info("[WaveChat] no hub set, so nothing is announced "
						+ "(config/wavechat/wavechat-server.json)");
			}
		});

		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			// Why community chat is off, for the ops (20-dic: only the hub's log said it).
			HubNotice.start(server, config, identity);
			if (identity != null && config != null && config.nativeRelay(true)) {
				nativeRelay = new NativeServerRelay(server, identity, configDir.resolve("native-dispatch.log"));
				// Names first, so the first line says "smp has started up".
				Thread names = new Thread(() -> {
					CommunityServers.refresh();
					announce(server, "%s has started up", false);
				}, "wavechat-community-servers");
				names.setDaemon(true);
				names.start();
				WaveMotes.LOGGER.info("[WaveChat] native shared-channel relay enabled (plain chat adapter)");
			}
		});
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			HubNotice.stop();
			announce(server, "%s stopped", true);
			if (nativeRelay != null) { nativeRelay.close(); nativeRelay = null; }
		});
		// Joins, leaves and deaths, the way ChatBridge has always passed them on.
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
				announcePlayer(handler.player.getGameProfile().getName() + " joined %s"));
		net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (entity instanceof net.minecraft.server.level.ServerPlayer player)
				announcePlayer(player.getCombatTracker().getDeathMessage().getString().replace("%", "%%"));
		});

		// A server that joined a community publishes its own public chat to
		// the hub, so the other servers see it. What the player typed, not the
		// decorated line: the other servers decorate it their own way.
		ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) -> {
			var relay = nativeRelay;
			String channel = config == null || identity == null ? "" : config.nativeCaptureChannel(identity.defaultChannel());
			if (relay == null || channel.isEmpty() || sender == null) return;
			String connection = connectionContext(sender);
			if (!connection.matches("[0-9a-f]{32}")) return;
			// The line was just shown; players with the mod learn which one it
			// is now, and which hub message it is once the hub answers.
			UUID who = sender.getUUID();
			long seq = lineSeq.computeIfAbsent(who, id -> new java.util.concurrent.atomic.AtomicLong()).incrementAndGet();
			var server = relay.server();
			tellNativePlayers(server, NativeLine.of(who, seq, ""));
			relay.publish(who, sender.getGameProfile().getName(), connection,
					channel, message.signedContent(), id -> tellNativePlayers(server, NativeLine.of(who, seq, id)));
		});

		// Turning `:shortcode:` into the emote for everybody, if the operator
		// asked for it. A decorator and not a mixin: this is the hook the game
		// has for exactly this, so it keeps working when Mojang moves the rest.
		ServerMessageDecoratorEvent.EVENT.register(
				ServerMessageDecoratorEvent.CONTENT_PHASE,
				(player, message) -> {
					if (config == null) {
						return message;
					}
					String plain = message.getString();
					String out = plain;

					// Checked BEFORE the shortcodes are expanded: what the
					// player typed is what has to be compared against what
					// was said, and expanding first would compare a glyph
					// with the text somebody wrote.
					if (config.checkReplies()) {
						ReplyGuard.Verdict verdict = ReplyGuard.check(out);
						if (verdict == ReplyGuard.Verdict.INVENTED) {
							out = ReplyGuard.defuse(out);
							WaveMotes.LOGGER.info("[WaveChat] {} quoted something "
									+ "nobody said", player == null ? "?"
									: player.getGameProfile().getName());
						}
						// Remembered after the check, so a message cannot
						// verify itself.
						ReplyGuard.remember(player == null ? ""
								: player.getGameProfile().getName(), plain);
					}

					if (config.expandShortcodes()) {
						out = ServerEmotes.expand(out, config.maxEmotes());
					}
					// Same text means the message is left exactly as it was,
					// styling and all. Rebuilding it would quietly flatten
					// whatever another mod had done to it.
					return plain.equals(out) ? message : Component.literal(out);
				});

		ServerPlayerEvents.AFTER_RESPAWN.register((previous, replacement, alive) -> {
			String shared = PlatformConnections.respawn(previous, replacement);
			connectionContexts.computeIfPresent(previous.getUUID(), (id, context) ->
					context.player() == previous ? new ConnectionContext(replacement,
							shared == null ? context.id() : shared) : context);
			// The client's player object also changes on respawn. Its old native
			// state deliberately rejects callbacks for that object, so announce
			// this connection again to let the new player acquire its own state.
			if (identity != null && ServerPlayNetworking.canSend(replacement, IdentityAnnouncement.TYPE)) {
				ServerPlayNetworking.send(replacement, new IdentityAnnouncement(identity.announcement()));
			}
		});

		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			String shared = PlatformConnections.joined(handler.player);
			connectionContexts.put(handler.player.getUUID(), new ConnectionContext(handler.player,
					shared == null ? UUID.randomUUID().toString().replace("-", "") : shared));
			RequiredLink.joined(handler.player, config, identity);
			HubNotice.joined(handler.player);
			if (identity != null && ServerPlayNetworking.canSend(handler.player, IdentityAnnouncement.TYPE)) {
				ServerPlayNetworking.send(handler.player, new IdentityAnnouncement(identity.announcement()));
			}
			if (config == null || config.hub().isEmpty()) {
				return;
			}
			// Only to somebody who can hear it. Sending a payload to a client
			// that does not know the type is how a mod disconnects people who
			// never installed it.
			if (!ServerPlayNetworking.canSend(handler.player, HubAnnouncement.TYPE)) {
				return;
			}
			ServerPlayNetworking.send(handler.player,
					new HubAnnouncement(config.hub()));
		});
		net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
			!(entity instanceof net.minecraft.server.level.ServerPlayer player) || !RequiredLink.pending(player));

		ServerPlayConnectionEvents.DISCONNECT.register(
				(handler, server) -> {
					RequiredLink.left(handler.player);
					lastAsked.remove(handler.player.getUUID());
					nativeClients.computeIfPresent(handler.player.getUUID(), (id, ready) -> ready.player() == handler.player ? null : ready);
					lastIdentityAsked.remove(handler.player.getUUID());
					var relay = nativeRelay;
					if (relay != null) relay.left(handler.player.getUUID(), connectionContext(handler.player));
					announcePlayer(handler.player.getGameProfile().getName() + " left %s");
					connectionContexts.computeIfPresent(handler.player.getUUID(), (id, context) -> context.player() == handler.player ? null : context);
				});
		net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(server -> RequiredLink.tick());
	}
	public static void enforceLink(net.minecraft.server.level.ServerPlayer player) { RequiredLink.joined(player, config, identity); }

	private static void identify(ServerPlayNetworking.Context context) {
		var player = context.player();
		if (player == null || !ServerPlayNetworking.canSend(player, IdentityGrant.TYPE)) return;
		if (identity == null) {
			ServerPlayNetworking.send(player, new IdentityGrant(""));
			return;
		}
		long now = System.currentTimeMillis();
		Long previous = lastIdentityAsked.get(player.getUUID());
		if (previous != null && now - previous < MIN_GAP_MILLIS) return;
		lastIdentityAsked.put(player.getUUID(), now);
		try {
			String connection = connectionContext(player);
			if (connection.isEmpty()) { ServerPlayNetworking.send(player, new IdentityGrant("")); return; }
			String proof = identity.proof(player.getUUID(), player.getGameProfile().getName(), connection, now / 1000L);
			ServerPlayNetworking.send(player, new IdentityGrant(proof));
		} catch (IllegalArgumentException invalid) {
			ServerPlayNetworking.send(player, new IdentityGrant(""));
		}
	}

	/**
	 * Answer one request for a signed note.
	 *
	 * <p>Who the note is about is read off the connection, never off the
	 * request. An empty answer is sent when this server does not sign, so the
	 * client knows to fall back instead of waiting.
	 */
	private static void vouchFor(ServerPlayNetworking.Context context) {
		var player = context.player();
		if (player == null) {
			return;
		}
		byte[] key = configDir == null ? null : UploadToken.secret(configDir);
		if (key == null) {
			ServerPlayNetworking.send(player, new TokenGrant(""));
			return;
		}
		long now = System.currentTimeMillis();
		Long previous = lastAsked.get(player.getUUID());
		if (previous != null && now - previous < MIN_GAP_MILLIS) {
			// Silently: a client asking too fast is a client with a bug, and
			// an error message it did not ask for helps nobody.
			return;
		}
		lastAsked.put(player.getUUID(), now);
		String token = UploadToken.mint(key,
				player.getUUID().toString().replace("-", ""),
				player.getGameProfile().getName(), now / 1000L);
		ServerPlayNetworking.send(player, new TokenGrant(token));
	}
}
