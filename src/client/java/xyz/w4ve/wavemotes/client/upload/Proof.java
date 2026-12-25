package xyz.w4ve.wavemotes.client.upload;

import java.io.ByteArrayOutputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

import com.mojang.authlib.exceptions.AuthenticationUnavailableException;
import com.mojang.authlib.minecraft.MinecraftSessionService;
import net.minecraft.client.Minecraft;

import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.hub.ServerVouch;

/**
 * Proving who is uploading, in one place instead of four.
 *
 * <p>There are two ways, and the caller does not have to care which happened.
 *
 * <ul>
 * <li><b>The server vouches.</b> If the server has the companion and a signing
 *     secret, it hands out a short signed note saying who this player is. It
 *     knows: they are connected. Nothing is asked of Mojang and the hub does
 *     not need a copy of the whitelist.</li>
 * <li><b>The Mojang dance.</b> Invent a {@code serverId}, join the session
 *     servers with it, and let the hub ask Mojang who joined with that id.
 *     What every server that has installed nothing still does, and what
 *     happens whenever the note does not arrive.</li>
 * </ul>
 *
 * <p>This existing at all is half the point. The dance used to be written out
 * four separate times -- three in {@link UploadService}, one in the direct
 * messages -- which is four places to keep in step and four places for the new
 * way to be forgotten.
 */
public record Proof(String vouch, String username, String serverId) {

	private static final SecureRandom RANDOM = new SecureRandom();

	/**
	 * Get whatever proof this server allows, preferring the signed note.
	 *
	 * <p>Blocks briefly, so it belongs on an upload thread. The dance blocked
	 * too -- it is an HTTPS round trip to Mojang -- so this is not a new rule.
	 */
	public static Proof obtain() throws Exception {
		String note = ServerVouch.obtain();
		if (note != null && !note.isBlank()) {
			return new Proof(note, "", "");
		}
		Minecraft mc = Minecraft.getInstance();
		var user = mc.getUser();
		String serverId=mojangServerId();
		// If the account is offline or cracked this throws, and the hub has no
		// way to confirm who you are. That is on purpose.
		MinecraftSessionService sessions = mc.getMinecraftSessionService();
		joinWithRetry(() -> sessions.joinServer(user.getProfileId(), user.getAccessToken(), serverId),
				RETRY_MILLIS);
		return new Proof("", user.getName(), serverId);
	}

	/** How long to wait before asking Mojang a second time. */
	public static final long RETRY_MILLIS = 2000;

	/** One call to Mojang's session servers. */
	@FunctionalInterface
	public interface Join {
		void run() throws Exception;
	}

	/**
	 * Join, and if Mojang's servers are the ones failing (a 5xx or no answer at
	 * all), wait a moment and try once more. PyraLeft got "Couldn't edit it:
	 * Status: 503" on 21-dic: authlib's own words for Mojang answering 503,
	 * shown as if WaveChat had broken. A refused account (offline, banned, a
	 * stale token) is not retried: asking again changes nothing.
	 */
	public static void joinWithRetry(Join join, long waitMillis) throws Exception {
		try {
			join.run();
			return;
		} catch (AuthenticationUnavailableException first) {
			WaveMotes.LOGGER.info("[WaveChat] Mojang did not answer ({}), trying once more", first.getMessage());
			Thread.sleep(waitMillis);
		}
		try {
			join.run();
		} catch (AuthenticationUnavailableException second) {
			throw new MojangDown(second);
		}
	}

	/**
	 * Mojang's session servers failed twice in a row. Its message is meant for
	 * the player, so every "Couldn't ...: %s" reads in plain words.
	 */
	public static final class MojangDown extends Exception {
		static final String KEY = "wavechat.proof.mojang_down";
		static final String FALLBACK = "Mojang's login servers did not answer. Try again in a moment.";

		MojangDown(Throwable cause) {
			super(FALLBACK, cause);
		}

		@Override
		public String getMessage() {
			try {
				String text = net.minecraft.client.resources.language.I18n.get(KEY);
				return text == null || text.equals(KEY) ? FALLBACK : text;
			} catch (Throwable notInGame) {
				return FALLBACK;
			}
		}
	}

    private static Object proofConnection;
    private static java.util.UUID proofProfile;
    private static String sharedServerId;
    /** All simultaneous WaveChat requests use the same Mojang challenge for this connection.
     * Different random IDs overwrite each other in Mojang while the other backend verifies.
     * This value is never persisted and changes with the account or Minecraft connection. */
    public static synchronized String mojangServerId(){
        var mc=Minecraft.getInstance();var profile=mc.getUser().getProfileId();var connection=mc.getConnection();
        if(sharedServerId==null||connection!=proofConnection||!profile.equals(proofProfile)){
            sharedServerId=randomServerId();proofConnection=connection;proofProfile=profile;
        }
        return sharedServerId;
    }

	/** True when this proof came from the server rather than from Mojang. */
	public boolean signed() {
		return !vouch.isEmpty();
	}

	/** The fields, for an {@code application/x-www-form-urlencoded} body. */
	public String asForm() {
		if (signed()) {
			return "vouch=" + encode(vouch);
		}
		return "username=" + encode(username) + "&serverId=" + encode(serverId);
	}

	/** The same fields, for a multipart body. */
	public void writeTo(ByteArrayOutputStream out, String boundary) throws Exception {
		if (signed()) {
			out.write(UploadService.field(boundary, "vouch", vouch));
			return;
		}
		out.write(UploadService.field(boundary, "username", username));
		out.write(UploadService.field(boundary, "serverId", serverId));
	}

	private static String encode(String value) {
		return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
	}

	/** The Mojang serverId is free text; with 128 random bits it does not repeat. */
	private static String randomServerId() {
		byte[] raw = new byte[16];
		RANDOM.nextBytes(raw);
		StringBuilder out = new StringBuilder(raw.length * 2);
		for (byte b : raw) {
			out.append(Character.forDigit((b >> 4) & 0xF, 16));
			out.append(Character.forDigit(b & 0xF, 16));
		}
		return out.toString();
	}
}
