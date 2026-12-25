package xyz.w4ve.wavemotes.client;

import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.upload.UploadService;
import xyz.w4ve.wavemotes.client.upload.UploadService.DiscordMember;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import net.minecraft.client.Minecraft;

/** Private cache of Discord members, used to suggest {@code @name} in chat. */
public final class DiscordMentions {
	private DiscordMentions() {}

	public record Entry(String mention, String label, String detail) {}
	public enum Target { SELF, OTHER, UNKNOWN }

	private static final int MAX_SUGGESTIONS = 50;
	private static final AtomicBoolean LOADING = new AtomicBoolean();
	private static volatile List<DiscordMember> members = List.of();
	private static volatile boolean loaded;
	private static volatile Runnable readyCallback;
    private static Object ownerConnection;
    private static java.util.UUID ownerAccount;
    private static String ownerEndpoint = "";
    private static long generation;

    /** Every read checks ownership, including a popup left open across /server. */
    private static synchronized long owner() {
        var client = Minecraft.getInstance();
        String endpoint = xyz.w4ve.wavemotes.client.hub.Hubs.upload();
        Object connection = client.getConnection();
        var account = client.getUser().getProfileId();
        if (connection != ownerConnection || !account.equals(ownerAccount) || !endpoint.equals(ownerEndpoint)) {
            generation++; ownerConnection = connection; ownerAccount = account; ownerEndpoint = endpoint;
            members = List.of(); loaded = false; readyCallback = null; LOADING.set(false);
        }
        return generation;
    }

	/** Preloads once a Minecraft session is available. Never blocks the game. */
	public static void init() {
		refresh();
	}

	public static void refresh() {
		refresh(null);
	}

	/** Reloads and, if requested from the popup, refreshes it when done. */
	public static void refresh(Runnable onReady) {
        long expected = owner();
        if (ownerConnection == null || ownerEndpoint.isBlank() || !WaveChatScope.active()) return;
		if (onReady != null) {
			readyCallback = onReady;
		}
		if (loaded && !LOADING.get()) {
			Runnable callback = readyCallback;
			readyCallback = null;
			if (callback != null) {
				Minecraft.getInstance().execute(callback);
			}
			return;
		}
		if (!LOADING.compareAndSet(false, true)) {
			return;
		}
		UploadService.discordMembers().whenComplete((result, error) -> Minecraft.getInstance().execute(() -> {
            if (owner() != expected) return;
			LOADING.set(false);
			if (error != null) {
				readyCallback = null;
				WaveMotes.LOGGER.debug("[WaveChat] could not preload Discord mentions: {}",
						error.toString());
				return;
			}
			List<DiscordMember> sorted = new ArrayList<>(result == null ? List.of() : result);
			sorted.sort(Comparator.comparing(DiscordMentions::label,
					String.CASE_INSENSITIVE_ORDER));
			members = List.copyOf(sorted);
			loaded = true;
			Runnable callback = readyCallback;
			readyCallback = null;
			if (callback != null) {
				Minecraft.getInstance().execute(callback);
			}
		}));
	}

	public static boolean loaded() {
        owner();
		return loaded;
	}

	/** Matches by nickname, username or linked IGN; the visible nickname is inserted. */
	public static List<Entry> matching(String prefix) {
        owner();
		if (members.isEmpty()) {
			if (!loaded && !LOADING.get()) {
				refresh();
			}
			return List.of();
		}
		String wanted = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
		List<Entry> out = new ArrayList<>();
		Set<String> seen = new LinkedHashSet<>();
		for (DiscordMember member : members) {
			if (!matches(member, wanted) || !seen.add(member.name().toLowerCase(Locale.ROOT))) {
				continue;
			}
			String detail = "inserta @" + member.mention();
			if (!member.ign().isBlank()) {
				detail += " · Minecraft: " + member.ign();
			}
			out.add(new Entry(member.mention(), label(member), detail));
			if (out.size() >= MAX_SUGGESTIONS) {
				break;
			}
		}
		return out;
	}

	private static boolean matches(DiscordMember member, String prefix) {
		return startsWith(member.name(), prefix)
				|| startsWith(member.display(), prefix)
				|| startsWith(member.ign(), prefix)
				|| startsWith(member.mention(), prefix);
	}

	private static String label(DiscordMember member) {
		String name = member.name();
		String display = member.display();
		if (!display.isBlank() && !display.equalsIgnoreCase(name)) {
			return "@" + name + " (" + display + ")";
		}
		return "@" + name;
	}

	/** Classifies an alias using the same uniqueness rule as the bot. */
	public static Target targetOf(String alias) {
        owner();
		String wanted = alias == null ? "" : alias.toLowerCase(Locale.ROOT);
		String self = "";
		try {
			self = Minecraft.getInstance().getUser().getName();
		} catch (Exception ignored) {}
		if (!self.isBlank() && wanted.equals(self.toLowerCase(Locale.ROOT))) {
			return Target.SELF;
		}
		DiscordMember found = null;
		for (DiscordMember member : members) {
			if (!equalsAlias(member, wanted)) {
				continue;
			}
			if (found != null && !found.id().equals(member.id())) {
				return Target.UNKNOWN;
			}
			found = member;
		}
		if (found == null) {
			return Target.UNKNOWN;
		}
		return !self.isBlank() && found.ign().equalsIgnoreCase(self)
				? Target.SELF : Target.OTHER;
	}

	private static boolean equalsAlias(DiscordMember member, String wanted) {
		return equalsIgnoreCase(member.name(), wanted)
				|| equalsIgnoreCase(member.display(), wanted)
				|| equalsIgnoreCase(member.ign(), wanted)
				|| equalsIgnoreCase(member.mention(), wanted);
	}

	private static boolean equalsIgnoreCase(String value, String lower) {
		return value != null && value.toLowerCase(Locale.ROOT).equals(lower);
	}

	private static boolean startsWith(String value, String prefix) {
		return value != null && value.toLowerCase(Locale.ROOT).startsWith(prefix);
	}
}
