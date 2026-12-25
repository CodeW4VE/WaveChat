package xyz.w4ve.wavemotes.server;

import com.google.gson.JsonObject;
import java.net.URI;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * The optional "link before you play" gate ({@code require_link}).
 *
 * <p>A player who joins is held in place while the hub is asked whether their
 * Minecraft account is linked to Discord. Linked players simply carry on. The
 * rest are disconnected with a fresh {@code /link} code and where to use it.
 *
 * <p>⚠️ It fails closed: if the hub cannot answer within {@link #DEADLINE_SECONDS}
 * seconds, the player is turned away with a "try again shortly" message. That is
 * the point of a requirement, but it means a hub outage keeps everyone out.
 *
 * <p>The network call never runs on the server thread, and an answer that
 * arrives for a connection that is no longer there is dropped.
 */
public final class RequiredLink {

	private RequiredLink() {
	}

	/** How long a joining player may wait for the hub before being turned away. */
	static final long DEADLINE_SECONDS = 20;

	@FunctionalInterface
	public interface Transport {
		JsonObject request(URI url, String token, JsonObject body) throws Exception;
	}

	/** Allowed, or not allowed with the link code to show the player. */
	public record Decision(boolean allowed, String code) {
	}

	/** Players still waiting for an answer, with when they started waiting. */
	private static final Map<ServerPlayer, Long> PENDING = new ConcurrentHashMap<>();

	/** Small and bounded: a burst of joins is turned away, not queued forever. */
	private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(
			2, 2, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<>(16),
			task -> {
				var thread = new Thread(task, "wavechat-required-link");
				thread.setDaemon(true);
				return thread;
			});

	public static boolean pending(ServerPlayer player) {
		return PENDING.containsKey(player);
	}

	public static void left(ServerPlayer player) {
		PENDING.remove(player);
	}

	/**
	 * Asks the hub about one player: opens a chat session with their signed
	 * proof, reads the link status and, if they are not linked, asks for a code.
	 */
	public static Decision check(String hub, String proof, Transport transport) throws Exception {
		var body = new JsonObject();
		body.addProperty("proof", proof);
		String token = transport.request(URI.create(hub + "/v2/chat/session"), "", body)
				.get("token").getAsString();

		var status = transport.request(URI.create(hub + "/v2/link/status"), token, null);
		var linked = status.get("linked");
		if (linked == null || !linked.isJsonPrimitive() || !linked.getAsJsonPrimitive().isBoolean()) {
			throw new IllegalArgumentException("invalid link status");
		}
		if (linked.getAsBoolean()) {
			return new Decision(true, "");
		}

		String code = transport.request(URI.create(hub + "/v2/link/code"), token, new JsonObject())
				.get("code").getAsString();
		if (!code.matches("[2-9A-Z]{3}-[2-9A-Z]{3}")) {
			throw new IllegalArgumentException("invalid link code");
		}
		return new Decision(false, code);
	}

	public static Component message(String code, String discord) {
		String where = discord.isBlank()
				? "this community's Discord (ask the admin for its invite)"
				: discord;
		return Component.literal("This server requires a linked Minecraft and Discord account.\n"
				+ "Your code: " + code + " (10 minutes).\n"
				+ "In Discord, open " + where + " and run /link " + code + " with the community bot.\n"
				+ "Then reconnect to play.");
	}

	private static Component unavailable() {
		return Component.literal("This server requires /link before playing. "
				+ "Account verification is unavailable; try connecting again shortly or contact the admin.");
	}

	private static void turnAway(ServerPlayer player, Component reason) {
		player.connection.disconnect(reason);
		left(player);
	}

	public static void joined(ServerPlayer player, ServerConfig config, IdentityBinding binding) {
		if (config == null || !config.requireLink()) {
			return;
		}
		var server = player.level().getServer();
		String connection = ServerSide.connectionContext(player);
		PENDING.put(player, System.nanoTime());

		if (binding == null) {
			turnAway(player, unavailable());
			return;
		}
		final String proof;
		try {
			proof = binding.proof(player.getUUID(), player.getGameProfile().getName(), connection,
					System.currentTimeMillis() / 1000);
		} catch (RuntimeException invalid) {
			turnAway(player, unavailable());
			return;
		}

		try {
			WORKER.execute(() -> {
				Decision decision = null;
				try {
					decision = check(binding.hub(), proof, NativeHttp::request);
				} catch (Exception hubUnavailable) {
					// Left null: the player is told verification is unavailable.
				}
				final Decision result = decision;
				server.execute(() -> {
					// The player may have left, reconnected, or timed out meanwhile.
					if (!pending(player)
							|| server.getPlayerList().getPlayer(player.getUUID()) != player
							|| !ServerSide.connectionContext(player).equals(connection)) {
						return;
					}
					if (result == null) {
						player.connection.disconnect(unavailable());
					} else if (!result.allowed()) {
						player.connection.disconnect(message(result.code(), config.linkDiscordUrl()));
					}
					left(player);
				});
			});
		} catch (RejectedExecutionException busy) {
			turnAway(player, unavailable());
		}
	}

	/** A queued request also has a deadline, so an unavailable hub cannot hold a player forever. */
	public static void tick() {
		long now = System.nanoTime();
		long deadline = TimeUnit.SECONDS.toNanos(DEADLINE_SECONDS);
		for (var entry : PENDING.entrySet()) {
			if (now - entry.getValue() > deadline) {
				turnAway(entry.getKey(), unavailable());
			}
		}
	}
}
