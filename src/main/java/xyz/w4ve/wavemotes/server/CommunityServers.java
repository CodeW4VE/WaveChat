package xyz.w4ve.wavemotes.server;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * The names of the other servers in this community, as players say them.
 *
 * <p>The hub knows a server as {@code i_3f9c...}; players know it as
 * {@code cmp}. This keeps the hub's list ({@code /v2/community/servers}) so a
 * chat line can say where it came from and {@code /chat cmp off} means
 * something. The list is public and small, read off the server thread, and a
 * missing name falls back to the raw id instead of hiding the message.
 */
public final class CommunityServers {

	private CommunityServers() {}

	private static final long REFRESH_NANOS = TimeUnit.MINUTES.toNanos(5);
	private static volatile Map<String, String> byInstance = Map.of();
	private static volatile long fetched;
	private static volatile boolean fetching;

	/** A name for a chat label: always something, never blocks. */
	public static String name(String instance) {
		refreshIfOld();
		String name = byInstance.get(instance);
		return name != null ? name : instance;
	}

	private record Tag(String label, String color) {}
	private static volatile Map<String, Tag> tags = Map.of();

	/**
	 * The "[smp] " in front of a line from that server, the way MineWave has
	 * always drawn it: label and brackets in the server's colour, not bold.
	 */
	public static net.minecraft.network.chat.MutableComponent tag(String instance) {
		refreshIfOld();
		Tag tag = tags.get(instance);
		String label = tag != null ? tag.label() : name(instance);
		var color = tag == null ? null : net.minecraft.ChatFormatting.getByName(tag.color());
		if (color == null || !color.isColor()) color = net.minecraft.ChatFormatting.GRAY;
		return net.minecraft.network.chat.Component.literal("[" + label + "] ").withStyle(color);
	}

	/** The instance players mean by {@code name}, or null. */
	public static String instance(String name) {
		refreshIfOld();
		String wanted = name.toLowerCase(Locale.ROOT);
		for (var entry : byInstance.entrySet()) {
			if (entry.getValue().equals(wanted)) return entry.getKey();
		}
		return null;
	}

	/** Every other server's name, sorted, for suggestions and for the list. */
	public static List<String> others() {
		refreshIfOld();
		IdentityBinding binding = ServerSide.identityBinding();
		String own = binding == null ? "" : binding.instance();
		var names = new TreeMap<String, String>();
		byInstance.forEach((instance, name) -> { if (!instance.equals(own)) names.put(name, instance); });
		return List.copyOf(names.keySet());
	}

	/**
	 * Off the server thread only: make sure a server that just joined has its
	 * name before its first line is shown. Asks the hub at most every ten
	 * seconds, so a stray id cannot turn every message into a request.
	 */
	public static void ensure(String instance) {
		if (byInstance.containsKey(instance)
				|| (fetched != 0 && System.nanoTime() - fetched < TimeUnit.SECONDS.toNanos(10))) return;
		refresh();
	}

	public static void forget() {
		byInstance = Map.of();
		tags = Map.of();
		fetched = 0;
	}

	/** Blocking; callers already off the server thread may want fresh names. */
	public static void refresh() {
		IdentityBinding binding = ServerSide.identityBinding();
		if (binding == null) return;
		try {
			JsonObject answer = NativeHttp.request(URI.create(binding.hub() + "/v2/community/servers"), "", null);
			var fresh = new ConcurrentHashMap<String, String>();
			var freshTags = new ConcurrentHashMap<String, Tag>();
			for (JsonElement row : answer.getAsJsonArray("servers")) {
				JsonObject server = row.getAsJsonObject();
				String instance = server.get("instance").getAsString();
				String name = server.get("name").getAsString();
				if (instance.matches("[A-Za-z0-9_.:-]{1,128}") && name.matches("[a-z0-9][a-z0-9_-]{0,23}")) {
					fresh.put(instance, name);
					String label = server.has("label") ? server.get("label").getAsString() : name;
					String color = server.has("color") ? server.get("color").getAsString() : "gray";
					if (label.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,23}") && color.matches("[a-z_]{1,16}")) {
						freshTags.put(instance, new Tag(label, color));
					}
				}
			}
			byInstance = Map.copyOf(fresh);
			tags = Map.copyOf(freshTags);
		} catch (Exception unavailable) {
			// Older hubs have no list; labels fall back to the id and /chat says so.
		} finally {
			fetched = System.nanoTime();
		}
	}

	private static void refreshIfOld() {
		if (fetching || (fetched != 0 && System.nanoTime() - fetched < REFRESH_NANOS)) return;
		if (ServerSide.identityBinding() == null) return;
		fetching = true;
		Thread thread = new Thread(() -> {
			try { refresh(); } finally { fetching = false; }
		}, "wavechat-community-servers");
		thread.setDaemon(true);
		thread.start();
	}
}
