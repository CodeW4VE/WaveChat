package xyz.w4ve.wavemotes.client.hub;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.server.TokenGrant;
import xyz.w4ve.wavemotes.server.TokenRequest;

/**
 * Asking the server we are on to vouch for us, instead of asking Mojang.
 *
 * <p>Uploading used to mean doing the Mojang dance: invent a {@code serverId},
 * join the session servers with it, and let the hub ask Mojang who that was.
 * It works, but every upload then depends on Mojang being reachable, and the
 * hub has to keep a copy of the whitelist to know whether that verified
 * account is allowed to upload at all.
 *
 * <p>The server we are playing on already knows both things for certain. If it
 * has the companion installed and a signing secret, it will say so in a short
 * signed note. If it has not, this quietly comes back empty and the dance
 * happens exactly as before -- nobody loses the ability to upload because
 * their server has not installed anything.
 *
 * <p>⚠️ The note is a credential. It goes to the hub in the upload and nowhere
 * else: never to chat, never to a log, never to a second address. It is worth
 * little (two minutes, single use) but "little" is not "nothing".
 */
public final class ServerVouch {

	private ServerVouch() {}

	/**
	 * How long an upload waits for the server to answer.
	 *
	 * <p>A round trip on a bad connection, and no more. Past this the dance is
	 * still there, so the cost of guessing wrong is a slower upload rather
	 * than a failed one.
	 */
	private static final long WAIT_MILLIS = 1500;

	/** Kept a moment short of the real expiry, so it is never spent late. */
	private static final long SAFETY_MILLIS = 15000;

	private static volatile String token;
	private static volatile long goodUntil;
	/** Set once the server has answered anything at all, empty note included. */
	private static volatile boolean answered;
	private static volatile boolean signs = true;
	private static volatile Thread waiting;

	public static void register() {
		ClientPlayNetworking.registerGlobalReceiver(TokenGrant.TYPE,
				(payload, context) -> {
					String note = payload.token();
					answered = true;
					if (note == null || note.isBlank()) {
						// An answer, and an important one: this server does not
						// sign, so stop asking it on every upload.
						signs = false;
						token = null;
					} else {
						signs = true;
						token = note;
						goodUntil = System.currentTimeMillis() + 120_000 - SAFETY_MILLIS;
					}
					Thread sleeper = waiting;
					if (sleeper != null) {
						LockSupport.unpark(sleeper);
					}
				});

		// A note belongs to one connection. Carrying one to the next server
		// would be handing a stranger something signed with somebody's name.
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> forget());
	}

	public static void forget() {
		token = null;
		goodUntil = 0;
		answered = false;
		signs = true;
	}

	/**
	 * A note for this upload, or null to do it the old way.
	 *
	 * <p>Called from an upload thread, never from the render thread: it waits.
	 */
	public static String obtain() {
		long now = System.currentTimeMillis();
		String have = token;
		if (have != null && now < goodUntil) {
			// Spent once. The hub refuses a note it has already seen, so
			// keeping it around would only turn the next upload into a
			// confusing failure.
			token = null;
			return have;
		}
		if (!signs) {
			return null;
		}
		if (!ClientPlayNetworking.canSend(TokenRequest.TYPE)) {
			// No server, or a server without the companion. Not an error.
			return null;
		}
		waiting = Thread.currentThread();
		try {
			answered = false;
			ClientPlayNetworking.send(new TokenRequest());
			long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(WAIT_MILLIS);
			while (!answered && System.nanoTime() < deadline) {
				LockSupport.parkNanos(deadline - System.nanoTime());
			}
		} catch (Exception bad) {
			WaveMotes.LOGGER.debug("[WaveChat] could not ask the server to vouch: {}",
					bad.toString());
			return null;
		} finally {
			waiting = null;
		}
		String got = token;
		if (got == null) {
			return null;
		}
		token = null;
		return got;
	}

	/** For the harness: what the client believes about this server. */
	public static boolean serverSigns() {
		return signs;
	}
}
