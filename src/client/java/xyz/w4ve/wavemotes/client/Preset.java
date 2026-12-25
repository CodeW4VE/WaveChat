package xyz.w4ve.wavemotes.client;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Everything in this mod that is about <b>one particular community</b>.
 *
 * <p>It is gathered here for one reason: so that the line between "WaveChat"
 * and "MineWave" is a file somebody can read, rather than fifty lines scattered
 * across forty classes. Publishing this mod means being able to answer "what in
 * here is yours and not mine?", and the honest answer has to be short.
 *
 * <p>None of it is required any more. Since a server says where its WaveChat
 * is (see {@code hub/}), these are <b>defaults for people already using
 * MineWave</b>, so that an install from before that existed keeps working
 * exactly as it did. Somebody running their own server never touches them.
 *
 * <p>What is deliberately <b>not</b> here, because it is not a preset: the
 * emote textures bundled in the jar. Those belong to the people who made them,
 * and a community's emotes are data, not code.
 */
public final class Preset {

	private Preset() {}

	/**
	 * The one name everything else is derived from.
	 *
	 * <p>Fork this mod for your own community and this is the line to change;
	 * everything below follows from it.
	 */
	public static final String DOMAIN = "w4ve.xyz";

	/** Where MineWave's own WaveChat answers. */
	public static final String API = "https://api." + DOMAIN + "/v1/";

	/** Where its downloads live, which is a different host on purpose. */
	public static final String SITE = "https://mine." + DOMAIN + "/";

	// The five addresses the mod used before a server could say where its
	// WaveChat is. They stay as the fallback, and nothing else reads them.
	public static final String MANIFEST_URL = API + "emotes/manifest.json";
	public static final String MEDIA_URL = API + "media/";
	public static final String MUSIC_URL = API + "music/";
	public static final String UPLOAD_URL = API + "upload";
	public static final String UPDATE_URL = SITE + "dl/wavechat-latest.json";

	/**
	 * The Minecraft servers of MineWave, where the mod turns itself on.
	 *
	 * <p>⚠️ Not the {@code .w4ve.xyz} suffix: that would also catch
	 * {@code api.w4ve.xyz}, which is not a game server. These are the six exact
	 * hosts, checked against DNS: the {@code smp.w4ve.xyz} forms without the
	 * {@code mine} do not exist.
	 */
	public static Set<String> servers() {
		Set<String> out = new LinkedHashSet<>();
		out.add("mine." + DOMAIN);
		for (String name : List.of("smp", "cmp", "cmp2", "mirror", "plugins")) {
			out.add(name + ".mine." + DOMAIN);
		}
		return out;
	}

	/** True for a host that belongs to this community, servers or otherwise. */
	public static boolean owns(String host) {
		if (host == null) {
			return false;
		}
		String value = host.toLowerCase(java.util.Locale.ROOT);
		return value.equals(DOMAIN) || value.endsWith("." + DOMAIN);
	}

	/**
	 * A second way in for the same hosts, used when TLS is being interfered
	 * with (see {@code WaveHttp}). Empty is a perfectly good answer.
	 */
	public static Map<String, String> mirrors() {
		return Map.of("api." + DOMAIN, "/api", "mine." + DOMAIN, "/mine");
	}

	/**
	 * What a host is supposed to resolve to, for the diagnostics that get
	 * written to the log when a connection fails. Names only, no addresses:
	 * this exists to tell somebody's antivirus apart from a real outage.
	 */
	public static String expected(String host) {
		if (("api." + DOMAIN).equals(host)) {
			return "api." + DOMAIN + " goes through Cloudflare: 104.x, 172.67.x "
					+ "or 2606:4700:x are right, anything else is being redirected.";
		}
		if (("mine." + DOMAIN).equals(host)) {
			return "mine." + DOMAIN + " is NOT behind Cloudflare: it points "
					+ "straight at our own machine, so a Cloudflare address here "
					+ "means something is in the way.";
		}
		return "";
	}
}
