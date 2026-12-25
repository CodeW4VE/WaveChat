package xyz.w4ve.wavemotes.client.hub;

import xyz.w4ve.wavemotes.client.WaveChatScope;
import xyz.w4ve.wavemotes.client.WaveMotesConfig;

/**
 * The one place the rest of the mod asks "where do I fetch this from?".
 *
 * <p>Every answer here follows the same rule: <b>what this server said, and if
 * it said nothing, what the config says</b>. That second half is why this
 * change is safe to ship. An install that has been talking to MineWave for
 * months keeps talking to MineWave, because MineWave's addresses are still
 * sitting in its config; a server that publishes a hub takes over for the
 * people playing on it; and a server with neither leaves the mod exactly as
 * quiet as it is today.
 *
 * <p>Nothing here blocks. The lookup happens on join, on its own thread, and
 * these methods only read what it left behind.
 */
public final class Hubs {

	private Hubs() {}

	/** Kick off discovery for the server just joined. */
	public static void onJoin() {
		String host = WaveChatScope.currentHost();
		if (host == null) {
			return;
		}
		WaveMotesConfig cfg = WaveMotesConfig.get();
		HubDirectory.discover(host, cfg.hubs.get(host), null);
	}

	/** The hub of the server being played on, or null. */
	public static Hub current() {
		if (NativeIdentity.announced()) return NativeIdentity.services();
		return HubDirectory.current();
	}

	/** True if this server said it can do that. */
	public static boolean can(String capability) {
		Hub hub = current();
		// With no hub the old behaviour is the answer: the features existed
		// before /hello did, and turning them all off on an ordinary server
		// would be a regression dressed as a feature.
		return hub == null ? !NativeIdentity.announced() && WaveChatScope.active() : hub.can(capability);
	}

	public static String media() {
		return endpoint("media", WaveMotesConfig.get().mediaBaseUrl);
	}

	public static String upload() {
		return endpoint("upload", WaveMotesConfig.get().uploadUrl);
	}

	public static String music() {
		return endpoint("music", WaveMotesConfig.get().musicBaseUrl);
	}

	/**
	 * Whether this server keeps songs for whoever cannot fetch one.
	 *
	 * <p>A hub that only runs jams says {@code music_no_cache}: then each player
	 * fetches the song on their own computer and nothing is asked of, or sent
	 * to, the server. Said as the exception so MineWave, and any hub from before
	 * the split, keeps meaning "songs are kept here".
	 */
	public static boolean musicCache() {
		Hub hub = current();
		if (hub == null) return !NativeIdentity.announced() && WaveChatScope.active();
		return hub.keepsSongs();
	}

	public static String musicFiles() {
		return endpoint("music_files", WaveMotesConfig.get().musicBaseUrl);
	}

	public static String emotes() {
		return endpoint("emotes", WaveMotesConfig.get().manifestUrl);
	}

	/**
	 * Where to look for a newer jar.
	 *
	 * <p><b>Never the server being played on.</b> Up to 5.0.5 a hub could name its
	 * own version file, and an update is a jar that runs on the player's computer:
	 * any server could announce "WaveChat 99" and one click installed whatever it
	 * served, checksum included, because the checksum came from the same place.
	 * It comes from WaveChat's own address, or from the one the player wrote in
	 * their config. A hub's {@code client} endpoint is still there for W4VE, which
	 * uses it to put the matching jar on a server that joins a community.
	 */
	public static String updates() {
		return updatesFrom(WaveMotesConfig.get().updateUrl);
	}

	/** The player's own address, or WaveChat's. No hub gets a say. */
	public static String updatesFrom(String configured) {
		return configured == null || configured.isBlank()
				? xyz.w4ve.wavemotes.client.Preset.UPDATE_URL : configured;
	}

	private static String endpoint(String name, String fallback) {
		Hub hub = current();
		if (hub == null) {
			return NativeIdentity.announced() || !WaveChatScope.active() ? "" : fallback;
		}
		String found = hub.endpoint(name);
		return found != null ? found : "";
	}

    /** Called on the game thread once asynchronous discovery has completed. */
    public static void servicesChanged() {
        xyz.w4ve.wavemotes.client.EmoteSync.onJoin();
        xyz.w4ve.wavemotes.client.update.VersionCheck.onJoin();
    }

	/**
	 * Write down this server's hub by hand, for whoever has no DNS to use.
	 *
	 * <p>Used by {@code /wc hub <url>}: it is saved for the host being played
	 * on, and asked immediately so the player finds out now whether it works,
	 * rather than the next time they join.
	 */
	public static boolean remember(String url) {
		String host = WaveChatScope.currentHost();
		if (host == null || url == null || url.isBlank()) {
			return false;
		}
		Hub hub = HubDirectory.ask(url.trim());
		if (hub == null) {
			return false;
		}
		WaveMotesConfig cfg = WaveMotesConfig.get();
		cfg.hubs.put(host, hub.base());
		cfg.save();
		HubDirectory.remember(host, hub);
		return true;
	}
}
