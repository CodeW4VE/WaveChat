package xyz.w4ve.wavemotes.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;

import xyz.w4ve.wavemotes.WaveMotes;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Where WaveChat is turned on.
 *
 * <p>Asked for by kades (2026-08-13): he uses the same client for MineWave and
 * for his development server, and the mod gets in the way there. By default it
 * only turns on for MineWave; anyone who wants it elsewhere adds it to the list.
 *
 * <p>The scope lives here and not spread across every piece: if each mixin
 * decided on its own, there would always be one that forgets and the mod would
 * look "half off".
 */
public final class WaveChatScope {
	private WaveChatScope() {}

	/** Listed servers only. */
	public static final String SCOPE_LISTED = "listed";
	/** Everywhere, the way it behaved up to 3.7.1. */
	public static final String SCOPE_EVERYWHERE = "everywhere";

	/**
	 * The MineWave servers. A bare {@code .w4ve.xyz} suffix will not do: that
	 * would also catch {@code api.w4ve.xyz} and friends, which are not game
	 * servers. Verified by DNS: all five resolve, and the
	 * {@code smp.w4ve.xyz} forms without the {@code mine} do not exist.
	 */
	public static Set<String> defaultServers() {
		return new LinkedHashSet<>(Preset.servers());
	}

	/**
	 * Host of the connected server, lowercase and without the port, or null if
	 * there is none (main menu or a local world).
	 */
	public static String currentHost() {
		Minecraft mc = Minecraft.getInstance();
		if (mc == null || mc.hasSingleplayerServer()) {
			return null;
		}
		ServerData data = mc.getCurrentServer();
		if (data == null || data.ip == null || data.ip.isBlank()) {
			return null;
		}
		return normalize(data.ip);
	}

	/** Strips the port and lowercases. Also good for whatever gets typed in. */
	public static String normalize(String address) {
		String host = address.trim().toLowerCase(Locale.ROOT);
		int slash = host.indexOf('/');
		if (slash >= 0) {
			host = host.substring(0, slash);
		}
		int colon = host.indexOf(':');
		if (colon >= 0) {
			host = host.substring(0, colon);
		}
		return host;
	}

	/**
	 * Whether WaveChat works here. Everything visible in the mod goes through
	 * this question.
	 *
	 * <p>A local world counts as "another server": the chat of your own world has
	 * no bridge and no emotes to show, and it is exactly where kades does not want it.
	 *
	 * <p>It has to be cheap: chat calls it once per line. That is why all that
	 * happens here is string comparison; the part that needs DNS is resolved by
	 * {@link #onJoin()} on its own thread, leaving the answer ready.
	 */
	public static boolean active() {
		if (xyz.w4ve.wavemotes.client.hub.NativeIdentity.announced())
			return true;
		if (xyz.w4ve.wavemotes.client.hub.HubDirectory.of(currentHost()) != null) return true;
		try {
			WaveMotesConfig cfg = WaveMotesConfig.get();
			if (SCOPE_EVERYWHERE.equals(cfg.serverScope)) {
				return true;
			}
			String host = currentHost();
			if (host == null) {
				return false;
			}
			return matches(cfg.enabledServers, host) || matchesByAddress(host);
		} catch (Throwable ignored) {
			// Outside the game (harness) there is no server: stay out of the way.
			return false;
		}
	}

	// --------------------------------------------------------- match by IP
	//
	// Some people have MineWave saved by IP, or with their own domain pointing at
	// the same place. Comparing names only would leave those people without the
	// mod, and they would think it broke, which is exactly the failure we cannot
	// afford. So if the name is not on the list, we check whether it leads to the
	// SAME machine as one of the listed servers.

	/** Host already resolved and its verdict. Volatile: written by the DNS thread. */
	private static volatile String resolvedHost;
	private static volatile boolean resolvedMatch;

	/**
	 * On connect. If the name is already listed the network is not touched; if it
	 * is not, it is resolved **in the background** (a DNS query on the render
	 * thread would freeze the game) and the verdict is stored for {@link #active()}.
	 */
	public static void onJoin() {
		resolvedHost = null;
		resolvedMatch = false;
		try {
			WaveMotesConfig cfg = WaveMotesConfig.get();
			String host = currentHost();
			if (host == null || SCOPE_EVERYWHERE.equals(cfg.serverScope)
					|| matches(cfg.enabledServers, host)) {
				return;
			}
			Set<String> listed = new LinkedHashSet<>(cfg.enabledServers);
			Thread thread = new Thread(() -> resolveInBackground(host, listed),
					"WaveChat-Scope-DNS");
			thread.setDaemon(true);
			thread.start();
		} catch (Throwable ignored) {
			// With no verdict it stays off, which is the safe default.
		}
	}

	private static void resolveInBackground(String host, Set<String> listed) {
		boolean match = false;
		try {
			Set<String> mine = addressesOf(host);
			if (!mine.isEmpty()) {
				for (String server : listed) {
					for (String address : addressesOf(normalize(server))) {
						if (mine.contains(address)) {
							match = true;
							break;
						}
					}
					if (match) {
						break;
					}
				}
			}
		} catch (Throwable ignored) {
			// match stays false
		}
		resolvedMatch = match;
		resolvedHost = host;
		if (match) {
			WaveMotes.LOGGER.info("[WaveChat] {} leads to a listed server: turned on", host);
		}
	}

	private static Set<String> addressesOf(String host) {
		Set<String> out = new LinkedHashSet<>();
		try {
			for (java.net.InetAddress address : java.net.InetAddress.getAllByName(host)) {
				out.add(address.getHostAddress());
			}
		} catch (Exception ignored) {
			// a host that does not resolve simply matches nobody
		}
		return out;
	}

	/** The verdict from the DNS thread, only if it belongs to the server we are still on. */
	private static boolean matchesByAddress(String host) {
		return resolvedMatch && host.equals(resolvedHost);
	}

	/**
	 * The part that can be checked without Minecraft. A listed server includes its
	 * subdomains, so adding {@code mydomain.com} also covers
	 * {@code mc.mydomain.com}: that is what people expect when they type it.
	 */
	public static boolean matches(Set<String> servers, String host) {
		if (servers == null || host == null || host.isEmpty()) {
			return false;
		}
		for (String raw : servers) {
			if (raw == null || raw.isBlank()) {
				continue;
			}
			String listed = normalize(raw);
			if (host.equals(listed) || host.endsWith("." + listed)) {
				return true;
			}
		}
		return false;
	}
}
