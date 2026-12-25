package xyz.w4ve.wavemotes.server;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import xyz.w4ve.wavemotes.WaveMotes;

/**
 * A short signed note saying who a player is, written by the server they are
 * already playing on.
 *
 * <p>The problem this replaces: to upload a screenshot, the client used to do
 * the Mojang dance. It invents a {@code serverId}, joins the session servers
 * with it as if it were logging into a premium server, and the hub then asks
 * Mojang who joined with that id. It works, and it has been working, but look
 * at what it costs. Every upload depends on Mojang being up (it has answered
 * 503 already). The hub has to keep a copy of the whitelist to know whether a
 * verified account is <em>allowed</em>. And the dance is written four separate
 * times in the client.
 *
 * <p>All of that to establish something the server already knows for certain.
 * The player is <em>connected</em>. They got past authentication minutes ago.
 * Being on the whitelist is not something to look up, it is something that
 * already happened. So the server says so, and signs it.
 *
 * <p>The signature is an HMAC over the note with a secret this server and its
 * hub both hold. That is the whole trust model, and it is worth being plain
 * about its shape: <b>anybody holding the secret can mint a note for any
 * player.</b> Which is exactly right -- the server can already speak as any
 * player -- but it does mean the secret is the server's identity, and a hub
 * with no secret configured must refuse notes rather than believe them.
 *
 * <p>Notes are short lived and carry a nonce, so one that leaks is worth
 * roughly nothing: it expires in {@value #LIFETIME_SECONDS} seconds and the
 * hub refuses a nonce it has already seen.
 */
public final class UploadToken {

	private UploadToken() {}

	/** Version prefix, so a later format can arrive without guessing. */
	public static final String VERSION = "wc1";

	/**
	 * How long a note is good for.
	 *
	 * <p>Long enough to pick a file and press send on a slow connection, short
	 * enough that a note somebody copied out of a log is already useless.
	 */
	public static final int LIFETIME_SECONDS = 120;

	private static final String SECRET_ENV = "WAVECHAT_UPLOAD_SECRET";
	private static final String SECRET_FILE = "upload-secret.txt";

	private static final SecureRandom RANDOM = new SecureRandom();
	private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();

	private static byte[] secret;
	private static boolean looked;

	/**
	 * The signing secret, or null if this server has none.
	 *
	 * <p>Deliberately not in {@code wavechat-server.json}: that file is meant
	 * to be opened, read and pasted into a support channel. A secret goes in
	 * the environment, or in a file of its own that can be locked down, and
	 * nowhere else.
	 */
	public static synchronized byte[] secret(Path configDir) {
		if (looked) {
			return secret;
		}
		looked = true;
		String fromEnv = System.getenv(SECRET_ENV);
		if (fromEnv != null && !fromEnv.isBlank()) {
			secret = fromEnv.trim().getBytes(StandardCharsets.UTF_8);
			WaveMotes.LOGGER.info("[WaveChat] signing uploads with the secret in ${}",
					SECRET_ENV);
			return secret;
		}
		Path path = configDir.resolve(SECRET_FILE);
		try {
			if (Files.isRegularFile(path)) {
				String text = Files.readString(path, StandardCharsets.UTF_8).trim();
				if (!text.isEmpty()) {
					secret = text.getBytes(StandardCharsets.UTF_8);
					WaveMotes.LOGGER.info("[WaveChat] signing uploads with the secret "
							+ "in {}", path);
					return secret;
				}
				WaveMotes.LOGGER.warn("[WaveChat] {} is empty, so uploads are not "
						+ "signed and clients will fall back to Mojang", path);
			}
		} catch (Exception bad) {
			WaveMotes.LOGGER.warn("[WaveChat] could not read {}: {}", path, bad.toString());
		}
		return secret;
	}

	/** For tests, and for a reload: forget what was found last time. */
	public static synchronized void forget() {
		secret = null;
		looked = false;
	}

	/**
	 * Sign a note for one player.
	 *
	 * <p>Format: {@code wc1.<payload>.<mac>}, both halves base64url without
	 * padding, the payload a small JSON object. Two pieces of software in two
	 * languages have to agree on this, so it is text a person can read in a
	 * log rather than a packed binary somebody has to reimplement.
	 */
	public static String mint(byte[] key, String uuid, String name, long nowSeconds) {
		String nonce = HexFormat.of().formatHex(randomBytes(12));
		String payload = "{\"u\":\"" + uuid + "\",\"n\":\"" + escape(name)
				+ "\",\"e\":" + (nowSeconds + LIFETIME_SECONDS)
				+ ",\"j\":\"" + nonce + "\"}";
		String body = VERSION + "." + B64.encodeToString(
				payload.getBytes(StandardCharsets.UTF_8));
		return body + "." + B64.encodeToString(sign(key, body));
	}

	/** HMAC-SHA256 of the note, which is what the hub recomputes. */
	public static byte[] sign(byte[] key, String body) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(key, "HmacSHA256"));
			return mac.doFinal(body.getBytes(StandardCharsets.UTF_8));
		} catch (Exception impossible) {
			// HmacSHA256 is required of every JVM. If it is missing, something
			// is wrong that pretending will not fix.
			throw new IllegalStateException("no HmacSHA256 in this JVM", impossible);
		}
	}

	/**
	 * Compare two signatures without leaking where they stop matching.
	 *
	 * <p>Not used on this side (the server only ever signs), but it lives next
	 * to {@link #sign} so anybody writing a checker finds it here instead of
	 * reaching for {@code equals}.
	 */
	public static boolean matches(byte[] a, byte[] b) {
		return MessageDigest.isEqual(a, b);
	}

	private static byte[] randomBytes(int count) {
		byte[] out = new byte[count];
		RANDOM.nextBytes(out);
		return out;
	}

	/**
	 * A player name in a JSON string.
	 *
	 * <p>Minecraft names cannot contain a quote or a backslash, but this is a
	 * name going into a signed document, and "cannot" is doing a lot of work
	 * in that sentence across proxies, offline servers and future versions.
	 */
	private static String escape(String text) {
		StringBuilder out = new StringBuilder(text.length() + 2);
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c == '"' || c == '\\') {
				out.append('\\').append(c);
			} else if (c < 0x20) {
				out.append(String.format("\\u%04x", (int) c));
			} else {
				out.append(c);
			}
		}
		return out.toString();
	}
}
