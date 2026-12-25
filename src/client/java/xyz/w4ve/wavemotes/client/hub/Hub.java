package xyz.w4ve.wavemotes.client.hub;

import java.util.Collections;
import java.util.Map;
import java.util.Set;

/**
 * What one server's WaveChat offers, and where.
 *
 * <p>This is the record that ends the mod's oldest limitation. Until now the
 * five addresses it uses (emotes, media, uploads, music, updates) were single
 * fields in the client config, pointing at MineWave. That is fine for exactly
 * one server in the world: the moment a second one runs WaveChat, one of the
 * two is wrong for everybody.
 *
 * <p>So a Hub is per server, discovered on join (see {@link HubDirectory}) and
 * remembered by host. What it can do comes with it, so the interface can hide
 * what this particular server does not have instead of showing a button that
 * quietly does nothing.
 */
public final class Hub {

	/** What a server can offer. Anything not in the set is simply not there. */
	public static final String MEDIA = "media";
	public static final String UPLOAD = "upload";
	public static final String DM = "dm";
	public static final String MUSIC = "music";
	public static final String EMOTES = "emotes";
	public static final String DISCORD = "discord";

	private final String base;
	private final String software;
	private final String version;
	private final Set<String> capabilities;
	private final Map<String, String> endpoints;

	public Hub(String base, String software, String version,
			Set<String> capabilities, Map<String, String> endpoints) {
		this.base = trimEnd(base);
		this.software = software == null ? "" : software;
		this.version = version == null ? "" : version;
		this.capabilities = capabilities == null ? Set.of() : Set.copyOf(capabilities);
		this.endpoints = endpoints == null ? Map.of() : Map.copyOf(endpoints);
	}

	public String base() {
		return base;
	}

	public String software() {
		return software;
	}

	public String version() {
		return version;
	}

	public Set<String> capabilities() {
		return Collections.unmodifiableSet(capabilities);
	}

	public boolean can(String what) {
		return capabilities.contains(what);
	}

	/**
	 * Whether songs are kept here for whoever cannot fetch one. A hub that only
	 * runs jams says {@code music_no_cache}; said as the exception so a hub from
	 * before the split keeps meaning "songs are kept here".
	 */
	public boolean keepsSongs() {
		return can(MUSIC) && !can("music_no_cache");
	}

	/**
	 * The full address of one of this hub's endpoints, or {@code null}.
	 *
	 * <p>The path comes from the hub itself rather than being assembled here:
	 * a hub behind a different prefix (someone sharing a domain) is then just a
	 * different answer, not a client that cannot talk to it.
	 */
	public String endpoint(String name) {
		String path = endpoints.get(name);
		if (path == null || path.isEmpty()) {
			return null;
		}
		if (path.startsWith("http://") || path.startsWith("https://")) {
			return path;
		}
		return base + (path.startsWith("/") ? path : "/" + path);
	}

	/** Same, but falling back to what the config says when this hub is silent. */
	public String endpointOr(String name, String fallback) {
		String found = endpoint(name);
		return found != null ? found : fallback;
	}

	private static String trimEnd(String text) {
		String value = text == null ? "" : text.trim();
		while (value.endsWith("/")) {
			value = value.substring(0, value.length() - 1);
		}
		return value;
	}

	@Override
	public String toString() {
		return "Hub[" + base + " " + software + " " + version + " " + capabilities + "]";
	}
}
