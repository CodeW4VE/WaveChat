package xyz.w4ve.wavemotes.client.dm;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;

import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.WaveHttp;
import xyz.w4ve.wavemotes.client.WaveMotesConfig;
import xyz.w4ve.wavemotes.client.WaveChatPaths;
import xyz.w4ve.wavemotes.client.reply.NotificationSound;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicBoolean;

/** Bandeja privada de WaveChat: sesion, sync incremental y cache local. */
public final class DirectMessages {
	private DirectMessages() {}

	public record Message(long id, String senderUuid, String senderName,
			String recipientUuid, String recipientName, String body, long created) {}

	public record Contact(String uuid, String name, String preview, long created, int unread) {}
	public record Friend(String uuid, String name, boolean online, String serverName,
			String serverAddress, long lastSeen) {}
	public record FriendRequest(String uuid, String name) {}
	public enum FriendState { NONE, OUTGOING, INCOMING, FRIEND }

	private record CacheData(String relay,String selfUuid, long cursor, List<Message> messages,
			Map<String, Long> seen, List<Friend> friends,
			List<FriendRequest> incoming, List<FriendRequest> outgoing) {}

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path CACHE = WaveChatPaths.root().resolve("direct-messages.json");
	private static final Object LOCK = new Object();
    private static final Object CACHE_WRITE_LOCK=new Object();
	private static final LinkedHashMap<Long, Message> MESSAGES = new LinkedHashMap<>();
	private static final Map<String, Long> SEEN = new HashMap<>();
	private static final AtomicBoolean SYNCING = new AtomicBoolean();
	private static final SystemToast.SystemToastId DM_TOAST = new SystemToast.SystemToastId(7_000L);
	private static final SystemToast.SystemToastId FRIEND_TOAST =
			new SystemToast.SystemToastId(7_000L);
	private static volatile List<Friend> friends = List.of();
	private static volatile List<FriendRequest> incoming = List.of();
	private static volatile List<FriendRequest> outgoing = List.of();
	private static volatile boolean socialLoaded;

	private static volatile String relay;
    private static volatile long epoch;
    private static volatile Object connection;
    private static volatile String token;
	private static volatile String selfUuid;
	private static volatile long cursor;
	private static volatile long nextSync;
	private static volatile Component status = Component.translatable("wavechat.dm.connecting");
	private static volatile boolean statusError;
	private static volatile CompletableFuture<String> loginFuture;

	public static void init() {
        // Load only after the active relay is known; IDs are local to that relay.
    }

	/** Called every tick; the network only runs once every four seconds. */
	public static void tick(Minecraft mc) {
		if (!xyz.w4ve.wavemotes.client.WaveChatScope.active() || !xyz.w4ve.wavemotes.client.hub.Hubs.can("dm") || mc.player == null || mc.getConnection() == null || System.currentTimeMillis() < nextSync) {
			return;
		}
		refreshContext();
        nextSync = System.currentTimeMillis() + 4_000;
		syncNow();
	}

	public static Component status() {
		return status;
	}

	public static boolean statusError() {
		return statusError;
	}

	public static String selfUuid() {
		String known = selfUuid;
		if (known != null && !known.isBlank()) {
			return known;
		}
		try {
			return cleanUuid(Minecraft.getInstance().getUser().getProfileId().toString());
		} catch (Exception ignored) {
			return "";
		}
	}

	/** The other side of a private conversation. */
	public record Partner(String uuid, String name) {}

	/** Who is on the other side of {@code message}, seen from this player. */
	public static Partner partnerOf(Message message) {
		boolean outgoing = message.senderUuid().equals(selfUuid());
		return outgoing ? new Partner(message.recipientUuid(), message.recipientName())
				: new Partner(message.senderUuid(), message.senderName());
	}

	/** A cached message by id, or null if it already fell out of the cache. */
	public static Message message(long id) {
		synchronized (LOCK) {
			return MESSAGES.get(id);
		}
	}

	/**
	 * The last person this player talked to in private, whichever side wrote last.
	 * It is what {@code /r} answers.
	 */
	public static Partner lastPartner() {
		String mine = selfUuid();
		if (mine.isEmpty()) {
			return null;
		}
		synchronized (LOCK) {
			return MESSAGES.values().stream()
					.filter(m -> m.senderUuid().equals(mine) || m.recipientUuid().equals(mine))
					.filter(m -> !m.senderUuid().equals(m.recipientUuid()))
					.max(Comparator.comparingLong(Message::id))
					.map(DirectMessages::partnerOf).orElse(null);
		}
	}

	public static List<Message> conversation(String otherUuid) {
		String other = cleanUuid(otherUuid);
		String mine = selfUuid();
		if (other.isEmpty() || mine.isEmpty()) {
			return List.of();
		}
		synchronized (LOCK) {
			return MESSAGES.values().stream()
					.filter(m -> (m.senderUuid().equals(mine) && m.recipientUuid().equals(other))
							|| (m.senderUuid().equals(other) && m.recipientUuid().equals(mine)))
					.sorted(Comparator.comparingLong(Message::id)).toList();
		}
	}

	public static List<Friend> friends() {
		return friends;
	}

	public static List<FriendRequest> incomingRequests() {
		return incoming;
	}

	public static List<FriendRequest> outgoingRequests() {
		return outgoing;
	}

	public static Friend friend(String uuid) {
		String clean = cleanUuid(uuid);
		return friends.stream().filter(friend -> friend.uuid().equals(clean)).findFirst().orElse(null);
	}

	public static FriendState friendState(String uuid) {
		String clean = cleanUuid(uuid);
		if (clean.isEmpty()) return FriendState.NONE;
		if (friends.stream().anyMatch(friend -> friend.uuid().equals(clean))) return FriendState.FRIEND;
		if (incoming.stream().anyMatch(request -> request.uuid().equals(clean))) return FriendState.INCOMING;
		if (outgoing.stream().anyMatch(request -> request.uuid().equals(clean))) return FriendState.OUTGOING;
		return FriendState.NONE;
	}

	public static CompletableFuture<Boolean> requestFriend(String uuid, String name) {
		return socialAction("friend_request", uuid, name);
	}

	public static CompletableFuture<Boolean> acceptFriend(String uuid, String name) {
		return socialAction("friend_accept", uuid, name);
	}

	public static CompletableFuture<Boolean> removeFriend(String uuid, String name) {
		return socialAction("friend_remove", uuid, name);
	}

	private static CompletableFuture<Boolean> socialAction(String action, String otherUuid,
			String otherName) {
		String uuid = cleanUuid(otherUuid);
		if (uuid.isEmpty() || uuid.equals(selfUuid())) {
			return CompletableFuture.completedFuture(false);
		}
		refreshContext();
        long expected=epoch;String endpoint=relay;
        status = Component.translatable("wavechat.friends.updating");
		statusError = false;
		return ensureSession().thenApplyAsync(activeToken -> {
            if(!contextCurrent(expected,endpoint))return false;
			JsonObject root = post(form(Map.of(
					"action", action,
					"token", activeToken,
					"otherUuid", uuid,
					"otherName", safeName(otherName))),endpoint);
            if(!contextCurrent(expected,endpoint))return false;
			parseSocial(root.getAsJsonObject("social"), false);
			status = Component.translatable("wavechat.dm.ready");
			statusError = false;
			nextSync = 0;
			saveCache();
			return true;
		}).exceptionally(error -> {
            if(!contextCurrent(expected,endpoint))return false;
			status = Component.translatable("wavechat.dm.error", rootMessage(error));
			statusError = true;
			return false;
		});
	}

	/** Unread messages in total. Used by the red badge in chat and the one in the menu. */
	public static int unreadCount() {
		return contacts().stream().mapToInt(Contact::unread).sum();
	}

	public static List<Contact> contacts() {
		String mine = selfUuid();
		if (mine.isEmpty()) {
			return List.of();
		}
		Map<String, Contact> result = new HashMap<>();
		synchronized (LOCK) {
			for (Message message : MESSAGES.values()) {
				boolean sent = message.senderUuid().equals(mine);
				String uuid = sent ? message.recipientUuid() : message.senderUuid();
				String name = sent ? message.recipientName() : message.senderName();
				long seen = SEEN.getOrDefault(uuid, 0L);
				Contact old = result.get(uuid);
				int unread = (old == null ? 0 : old.unread())
						+ (!sent && message.id() > seen ? 1 : 0);
				if (old == null || message.id() >= old.created()) {
					result.put(uuid, new Contact(uuid, name, message.body(), message.id(), unread));
				} else if (unread != old.unread()) {
					result.put(uuid, new Contact(uuid, old.name(), old.preview(), old.created(), unread));
				}
			}
		}
		return result.values().stream()
				.sorted(Comparator.comparingLong(Contact::created).reversed()).toList();
	}

	public static void markRead(String otherUuid) {
		String other = cleanUuid(otherUuid);
		long newest = conversation(other).stream().mapToLong(Message::id).max().orElse(0);
        boolean changed;
        synchronized(LOCK){changed=newest>SEEN.getOrDefault(other,0L);if(changed)SEEN.put(other,newest);}
        if(changed)saveCache();
	}

	public static CompletableFuture<Boolean> send(String recipientUuid,
			String recipientName, String rawBody) {
		String uuid = cleanUuid(recipientUuid);
		String body = String.join(" ", rawBody == null ? new String[0]
				: rawBody.strip().split("\\s+")).strip();
		if (uuid.isEmpty() || body.isEmpty() || body.length() > 500) {
			return CompletableFuture.completedFuture(false);
		}
		refreshContext();
        long expected=epoch;String endpoint=relay;
        status = Component.translatable("wavechat.dm.sending");
		statusError = false;
		return ensureSession().thenApplyAsync(activeToken -> {
            if(!contextCurrent(expected,endpoint))return false;
			JsonObject root = post(form(Map.of(
					"action", "dm_send", "token", activeToken,
					"recipientUuid", uuid,
					"recipientName", safeName(recipientName),
					"body", body)),endpoint);
			if(!contextCurrent(expected,endpoint)) return false;
            Message sent = parseMessage(root.getAsJsonObject("message"));
			merge(List.of(sent), false);
			status = Component.translatable("wavechat.dm.ready");
			nextSync = 0;
			return true;
		}).exceptionally(error -> {
            if(!contextCurrent(expected,endpoint))return false;
			status = Component.translatable("wavechat.dm.error", rootMessage(error));
			statusError = true;
			return false;
		});
	}

	public static void syncNow() {
        refreshContext();
        long expected=epoch;String endpoint=relay;
		if (!SYNCING.compareAndSet(false, true)) {
			return;
		}
		String[] presence = presenceOf(Minecraft.getInstance());
		ensureSession().thenAcceptAsync(activeToken -> {
			try {
                if(!contextCurrent(expected,endpoint))return;
				JsonObject root = post(form(Map.of(
						"action", "dm_sync", "token", activeToken,
						"after", String.valueOf(cursor),
						"serverName", presence[0],
						"serverAddress", presence[1])),endpoint);
				List<Message> fresh = new ArrayList<>();
				JsonArray list = root.getAsJsonArray("messages");
				if (list != null) {
					for (JsonElement element : list) {
						fresh.add(parseMessage(element.getAsJsonObject()));
					}
				}
				if(!contextCurrent(expected,endpoint))return;
                merge(fresh, true);
				cursor = Math.max(cursor, root.get("cursor").getAsLong());
				parseSocial(root.getAsJsonObject("social"), true);
				status = Component.translatable("wavechat.dm.ready");
				statusError = false;
				saveCache();
			} catch (Exception e) {
                if(!contextCurrent(expected,endpoint))return;
				if (e.getMessage() != null && e.getMessage().contains("HTTP 401")) {
					token = null;
					loginFuture = null;
					nextSync = System.currentTimeMillis() + 1_000;
				} else {
					nextSync = System.currentTimeMillis() + 15_000;
				}
				status = Component.translatable("wavechat.dm.offline", rootMessage(e));
				statusError = true;
			} finally {
				SYNCING.set(false);
			}
		});
	}

	private static String[] presenceOf(Minecraft mc) {
		try {
			ServerData server = mc.getCurrentServer();
			if (server != null) {
				return new String[] {
						server.name == null ? "Server" : server.name,
						server.ip == null ? "" : server.ip
				};
			}
			if (mc.hasSingleplayerServer() && mc.getSingleplayerServer() != null) {
				return new String[] {
						mc.getSingleplayerServer().getWorldData().getLevelName(), "singleplayer"
				};
			}
		} catch (Exception ignored) {
		}
		return new String[] {"Minecraft", ""};
	}

	private static synchronized void refreshContext() {
        Minecraft mc=Minecraft.getInstance();
        String endpoint=xyz.w4ve.wavemotes.client.hub.Hubs.upload();
        if(!java.util.Objects.equals(relay,endpoint) || connection!=mc.getConnection()){
            boolean changedRelay=!java.util.Objects.equals(relay,endpoint);
            epoch++;token=null;loginFuture=null;connection=mc.getConnection();relay=endpoint;
            if(changedRelay){synchronized(LOCK){MESSAGES.clear();SEEN.clear();cursor=0;} friends=List.of();incoming=List.of();outgoing=List.of();socialLoaded=false;loadCache();}
        }
    }
    private static CompletableFuture<String> ensureSession() {
        refreshContext();
        long expected=epoch;String endpoint=relay;
		if (token != null && !token.isBlank()) {
			return CompletableFuture.completedFuture(token);
		}
		synchronized (DirectMessages.class) {
			if (loginFuture != null) {
				return loginFuture;
			}
			status = Component.translatable("wavechat.dm.connecting");
			statusError = false;
			loginFuture = CompletableFuture.supplyAsync(() -> {
				try {
					// The same proof the uploads use: the server's signed note
					// if it has one, the Mojang dance if it has not.
					var proof = xyz.w4ve.wavemotes.client.upload.Proof.obtain();
					JsonObject root = post(proof.signed()
							? form(Map.of("vouch", proof.vouch(), "action", "dm_login"))
							: form(Map.of("username", proof.username(),
									"serverId", proof.serverId(),
									"action", "dm_login")),endpoint);
					if(!contextCurrent(expected,endpoint))throw new IllegalStateException("server changed during private session login");
                    String loggedUuid = cleanUuid(root.get("uuid").getAsString());
					if (loggedUuid.isEmpty()) {
						throw new IllegalStateException("the relay sent an invalid UUID");
					}
					synchronized (LOCK) {
						if (selfUuid != null && !selfUuid.isBlank() && !selfUuid.equals(loggedUuid)) {
							MESSAGES.clear();
							SEEN.clear();
							cursor = 0;
						}
						selfUuid = loggedUuid;
					}
					token = root.get("token").getAsString();
					status = Component.translatable("wavechat.dm.ready");
					statusError = false;
					return token;
				} catch (Exception e) {
					throw new CompletionException(e);
				}
			});
			loginFuture.whenComplete((ok, error) -> {
				if (error != null && contextCurrent(expected,endpoint)) {
					status = Component.translatable("wavechat.dm.offline", rootMessage(error));
					statusError = true;
					nextSync = System.currentTimeMillis() + 60_000;
					synchronized (DirectMessages.class) {
						loginFuture = null;
					}
					SYNCING.set(false);
				}
			});
			return loginFuture;
		}
	}

	private static void merge(List<Message> fresh, boolean notifyIncoming) {
		boolean notify = false;
		Message newestIncoming = null;
        List<Message> shownInChat=new ArrayList<>();
        long expected=epoch;String endpoint=relay;
		String mine = selfUuid();
		synchronized (LOCK) {
			for (Message message : fresh) {
				boolean isNew = !MESSAGES.containsKey(message.id());
				MESSAGES.put(message.id(), message);
                if(isNew && (message.senderUuid().equals(mine) || message.recipientUuid().equals(mine))
                    && (!notifyIncoming || cursor>0 || System.currentTimeMillis()-message.created()<600_000))shownInChat.add(message);
				if (isNew && notifyIncoming && message.recipientUuid().equals(mine)
						&& (cursor > 0 || System.currentTimeMillis() - message.created() < 600_000)) {
					notify = true;
					newestIncoming = message;
				}
			}
			while (MESSAGES.size() > 1_000) {
				MESSAGES.remove(MESSAGES.keySet().iterator().next());
			}
		}
		if(!shownInChat.isEmpty()) Minecraft.getInstance().execute(() -> {
            var mc=Minecraft.getInstance();
            if(!contextCurrent(expected,endpoint) || mc.getConnection()!=connection || !xyz.w4ve.wavemotes.client.WaveChatScope.active())return;
            for(Message item:shownInChat) mc.gui.getChat().addMessage(WhisperCommands.displayed(item,mine));
        });
        if (notify) {
			Message shown = newestIncoming;
			Minecraft.getInstance().execute(() -> {
				if(!contextCurrent(expected,endpoint) || Minecraft.getInstance().getConnection()!=connection)return;
                NotificationSound.playConfigured();
				SystemToast.addOrUpdate(Minecraft.getInstance().getToasts(), DM_TOAST,
						Component.translatable("wavechat.dm.received", shown.senderName()),
						Component.literal(shown.body()));
			});
		}
		saveCache();
	}

	private static void parseSocial(JsonObject social, boolean notifyRequests) {
		if (social == null) {
			return;
		}
		Set<String> previousIncoming = new HashSet<>();
		for (FriendRequest request : incoming) {
			previousIncoming.add(request.uuid());
		}
		List<Friend> parsedFriends = new ArrayList<>();
		JsonArray friendList = social.getAsJsonArray("friends");
		if (friendList != null) {
			for (JsonElement element : friendList) {
				JsonObject item = element.getAsJsonObject();
				String uuid = cleanUuid(string(item, "uuid"));
				if (!uuid.isEmpty()) {
					parsedFriends.add(new Friend(uuid, safeName(string(item, "name")),
							bool(item, "online"), string(item, "serverName"),
							string(item, "serverAddress"), number(item, "lastSeen")));
				}
			}
		}
		List<FriendRequest> parsedIncoming = parseRequests(social.getAsJsonArray("incoming"));
		List<FriendRequest> parsedOutgoing = parseRequests(social.getAsJsonArray("outgoing"));
		friends = List.copyOf(parsedFriends);
		incoming = List.copyOf(parsedIncoming);
		outgoing = List.copyOf(parsedOutgoing);

		if (notifyRequests && socialLoaded) {
			FriendRequest added = parsedIncoming.stream()
					.filter(request -> !previousIncoming.contains(request.uuid()))
					.findFirst().orElse(null);
			if (added != null) {
				Minecraft.getInstance().execute(() -> {
					NotificationSound.playConfigured();
					SystemToast.addOrUpdate(Minecraft.getInstance().getToasts(), FRIEND_TOAST,
							Component.translatable("wavechat.friends.request_title"),
							Component.translatable("wavechat.friends.request_received", added.name()));
				});
			}
		}
		socialLoaded = true;
	}

	private static List<FriendRequest> parseRequests(JsonArray items) {
		if (items == null) return List.of();
		List<FriendRequest> parsed = new ArrayList<>();
		for (JsonElement element : items) {
			JsonObject item = element.getAsJsonObject();
			String uuid = cleanUuid(string(item, "uuid"));
			if (!uuid.isEmpty()) {
				parsed.add(new FriendRequest(uuid, safeName(string(item, "name"))));
			}
		}
		return parsed;
	}

	private static String string(JsonObject root, String key) {
		JsonElement value = root == null ? null : root.get(key);
		return value == null || value.isJsonNull() ? "" : value.getAsString();
	}

	private static boolean bool(JsonObject root, String key) {
		JsonElement value = root == null ? null : root.get(key);
		return value != null && !value.isJsonNull() && value.getAsBoolean();
	}

	private static long number(JsonObject root, String key) {
		JsonElement value = root == null ? null : root.get(key);
		return value == null || value.isJsonNull() ? 0L : value.getAsLong();
	}

	private static JsonObject post(String body,String endpoint) {
		try {
			HttpRequest request = HttpRequest.newBuilder(
					URI.create(endpoint))
					.header("Accept", "application/json")
					.header("Content-Type", "application/x-www-form-urlencoded")
					.header("User-Agent", "WaveChat/" + WaveMotes.MOD_ID)
					.timeout(Duration.ofSeconds(30))
					.POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
					.build();
			HttpResponse<String> response = WaveHttp.send(
					request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
			if (response.statusCode() != 200) {
				throw new IllegalStateException("HTTP " + response.statusCode() + " "
						+ (response.body() == null ? "" : response.body().strip()));
			}
			return JsonParser.parseString(response.body()).getAsJsonObject();
		} catch (Exception e) {
			throw new CompletionException(e);
		}
	}

	private static String form(Map<String, String> values) {
		return values.entrySet().stream().map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8)
				+ "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
				.reduce((a, b) -> a + "&" + b).orElse("");
	}

	private static Message parseMessage(JsonObject item) {
		return new Message(item.get("id").getAsLong(),
				cleanUuid(item.get("senderUuid").getAsString()), item.get("senderName").getAsString(),
				cleanUuid(item.get("recipientUuid").getAsString()), item.get("recipientName").getAsString(),
				item.get("body").getAsString(), item.get("created").getAsLong());
	}

	private static String cleanUuid(String value) {
		String clean = value == null ? "" : value.replace("-", "").toLowerCase();
		return clean.matches("[0-9a-f]{32}") ? clean : "";
	}

	private static String safeName(String value) {
		String name = value == null ? "Player" : value.strip();
		return name.matches("[A-Za-z0-9_]{1,16}") ? name : "Player";
	}

	private static String rootMessage(Throwable error) {
		Throwable current = error;
		while (current.getCause() != null) {
			if (current instanceof xyz.w4ve.wavemotes.client.upload.Proof.MojangDown) {
				return current.getMessage();
			}
			current = current.getCause();
		}
		String kind = current.getClass().getSimpleName();
		// Mojang refused to vouch for this player: an offline account, or its
		// servers down. A Java class name told nobody anything (21-dic).
		if (kind.contains("ForbiddenOperation") || kind.contains("AuthenticationUnavailable")
				|| kind.contains("InvalidCredentials")) {
			return net.minecraft.client.resources.language.I18n.get("wavechat.dm.sign_in_failed");
		}
		String message = current.getMessage();
		return message == null || message.isBlank() ? kind : message;
	}

	private static boolean cacheCompatible(String storedRelay,String currentRelay,boolean legacy){
        return storedRelay==null?legacy:java.util.Objects.equals(storedRelay,currentRelay);
    }
    private static boolean contextCurrent(long expected,String endpoint){
        return expected==epoch&&java.util.Objects.equals(endpoint,xyz.w4ve.wavemotes.client.hub.Hubs.upload())&&connection==Minecraft.getInstance().getConnection();
    }
    private static Path cachePath(){
        if(relay==null)return CACHE;
        try{String key=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest((relay+"|"+Minecraft.getInstance().getUser().getProfileId()).getBytes(StandardCharsets.UTF_8))).substring(0,16);
            return CACHE.resolveSibling("direct-messages-"+key+".json");
        }catch(Exception e){throw new IllegalStateException(e);}
    }
    private static void loadCache() {
        Path cache=cachePath();
		try {
            if(!Files.isRegularFile(cache)){
                if(java.util.Objects.equals(relay,WaveMotesConfig.get().uploadUrl) && Files.isRegularFile(CACHE))cache=CACHE;
                else return;
            }
			CacheData data = GSON.fromJson(Files.readString(cache), CacheData.class);
            if(data==null)return;
            boolean legacy=cache.equals(CACHE)&&java.util.Objects.equals(relay,WaveMotesConfig.get().uploadUrl);
            if(!cacheCompatible(data.relay(),relay,legacy)){
                Path backup=cache.resolveSibling(cache.getFileName()+".before-relay-fix");
                if(!Files.exists(backup))Files.copy(cache,backup);
                return;
            }
            try{if(!cleanUuid(data.selfUuid()).equals(cleanUuid(Minecraft.getInstance().getUser().getProfileId().toString())))return;}catch(Exception ignored){}
			selfUuid = cleanUuid(data.selfUuid());
			cursor = Math.max(0, data.cursor());
			if (data.messages() != null) {
				for (Message message : data.messages()) {
					MESSAGES.put(message.id(), message);
				}
			}
			if (data.seen() != null) {
				SEEN.putAll(data.seen());
			}
			if (data.friends() != null) {
				friends = data.friends().stream().map(friend -> new Friend(friend.uuid(),
						friend.name(), false, "", "", friend.lastSeen())).toList();
			}
			incoming = data.incoming() == null ? List.of() : List.copyOf(data.incoming());
			outgoing = data.outgoing() == null ? List.of() : List.copyOf(data.outgoing());
		} catch (Exception e) {
			WaveMotes.LOGGER.warn("[WaveChat] unreadable DM cache: {}", e.toString());
		}
	}

	private static void saveCache() {
        synchronized(CACHE_WRITE_LOCK) {
		try {
			CacheData data;
            Path cache;
			synchronized (LOCK) {
				cache=cachePath();
                data = new CacheData(relay,selfUuid, cursor, List.copyOf(MESSAGES.values()),
						Map.copyOf(SEEN), friends, incoming, outgoing);
			}
			Files.createDirectories(cache.getParent());
			Path tmp = cache.resolveSibling(cache.getFileName() + ".tmp");
			Files.writeString(tmp, GSON.toJson(data), StandardCharsets.UTF_8);
			Files.move(tmp, cache, StandardCopyOption.REPLACE_EXISTING,
					StandardCopyOption.ATOMIC_MOVE);
		} catch (Exception e) {
			WaveMotes.LOGGER.debug("[WaveChat] could not save the DM cache: {}", e.toString());
		}
        }
	}
}
