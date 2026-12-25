import java.nio.charset.StandardCharsets;
import java.util.Base64;

import xyz.w4ve.wavemotes.server.UploadToken;

/**
 * The signed note, checked from the side that writes it.
 *
 * <p>Half of this is what Java can check on its own: that a note has the shape
 * the format says, that the signature is over the right bytes, that two notes
 * are never the same. The other half it cannot check at all, because the thing
 * that has to accept the note is written in Python and lives somewhere else.
 *
 * <p>So it also prints a note on standard output, and
 * {@code WaveChat-Server/tools/test_cross_sign.py} feeds exactly that to the
 * real verifier. Two implementations of one format is the only way to find out
 * that they disagree, and they always disagree about something -- last time it
 * was {@code json.dumps} putting a space after the colon.
 */
public final class VouchCheck {

	static int failures = 0;

	static void check(String what, boolean ok) {
		System.out.println((ok ? "  ok    " : "  FALLA ") + what);
		if (!ok) {
			failures++;
		}
	}

	public static void main(String[] args) {
		byte[] key = "un secreto cualquiera".getBytes(StandardCharsets.UTF_8);
		String uuid = "466a0fbd7b87431cab58c1887f577deb";
		long now = System.currentTimeMillis() / 1000L;

		System.out.println("-- the shape of a note --");
		String token = UploadToken.mint(key, uuid, "TVTvirus", now);
		String[] parts = token.split("\\.");
		check("three parts", parts.length == 3);
		check("the version comes first", "wc1".equals(parts[0]));
		String payload = new String(Base64.getUrlDecoder().decode(parts[1]),
				StandardCharsets.UTF_8);
		check("the payload is readable JSON", payload.startsWith("{")
				&& payload.contains("\"u\":\"" + uuid + "\""));
		check("it carries the name", payload.contains("\"n\":\"TVTvirus\""));
		check("it expires", payload.contains("\"e\":" + (now + UploadToken.LIFETIME_SECONDS)));
		check("it carries a nonce", payload.contains("\"j\":\""));
		check("no padding on the base64", !token.contains("="));

		System.out.println("\n-- what the signature covers --");
		byte[] mac = UploadToken.sign(key, parts[0] + "." + parts[1]);
		check("the mac is over version.payload",
				Base64.getUrlEncoder().withoutPadding().encodeToString(mac)
						.equals(parts[2]));
		check("another secret gives another mac",
				!UploadToken.matches(mac, UploadToken.sign(
						"otro".getBytes(StandardCharsets.UTF_8),
						parts[0] + "." + parts[1])));
		check("one changed character changes the mac",
				!UploadToken.matches(mac, UploadToken.sign(key,
						parts[0] + "." + parts[1] + "x")));

		System.out.println("\n-- two notes are never the same --");
		String again = UploadToken.mint(key, uuid, "TVTvirus", now);
		check("same player, same second, different note", !token.equals(again));

		System.out.println("\n-- a name that tries to break the JSON --");
		String odd = UploadToken.mint(key, uuid, "a\"b\\c", now);
		String oddPayload = new String(Base64.getUrlDecoder().decode(odd.split("\\.")[1]),
				StandardCharsets.UTF_8);
		check("quotes and backslashes are escaped",
				oddPayload.contains("\"n\":\"a\\\"b\\\\c\""));

		// For the Python side. Printed last so a reader sees the checks first.
		System.out.println("\nTOKEN " + token);
		System.out.println("TOKEN_ODD " + odd);

		System.out.println("\n" + failures + " fallos");
		System.exit(failures == 0 ? 0 : 1);
	}
}
