package xyz.w4ve.wavemotes.client.dm;

import com.mojang.authlib.GameProfile;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.resources.ResourceLocation;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A player's face for the mod's lists.
 *
 * <p>The skin is requested once per player and kept: {@code SkinManager} does
 * cache to disk, but asking it every frame means building a
 * {@code GameProfile} sixty times a second for nothing.
 *
 * <p>While the skin has not arrived we draw a flat square instead of Steve's
 * face: the list must not jump in colour once loading finishes.
 */
public final class PlayerFaces {
	private PlayerFaces() {}

	private static final Map<UUID, ResourceLocation> CACHE = new ConcurrentHashMap<>();
 private static final Map<UUID, Long> ASKED = new ConcurrentHashMap<>();

	private static final Map<String, Object> BY_NAME = new ConcurrentHashMap<>();
	/** uuid -> {texture value, signature, saved at}: the profile, so the next session needs no lookup. */
	private static final Map<UUID, String[]> TEXTURES = new ConcurrentHashMap<>();
	private static final long NAME_FRESH = 7L * 24 * 3600_000, SKIN_FRESH = 3L * 24 * 3600_000;
	private static final Map<String, Long> NAME_AT = new ConcurrentHashMap<>();
	private static volatile boolean loaded;

	private static java.nio.file.Path store() {
		return net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("wavechat").resolve("faces.tsv");
	}

	/** Names and skins already found, from earlier sessions: the faces show at once, without asking anyone. */
	private static void load() {
		if (loaded) return;
		synchronized (PlayerFaces.class) {
			if (loaded) return;
			try {
				var file = store();
				if (java.nio.file.Files.exists(file)) for (String line : java.nio.file.Files.readAllLines(file)) {
					String[] f = line.split("\t");
					if (f.length == 4 && f[0].equals("n") && parse(f[2]) != null) {
						BY_NAME.put(f[1], parse(f[2]));
						NAME_AT.put(f[1], Long.parseLong(f[3]));
					} else if (f.length == 5 && f[0].equals("t") && parse(f[1]) != null) {
						TEXTURES.put(parse(f[1]), new String[] {f[2], f[3].equals("-") ? null : f[3], f[4]});
					}
				}
			} catch (Exception unreadable) {
				// A broken file only means looking people up again.
			}
			loaded = true;
		}
	}

	private static synchronized void save() {
		try {
			var out = new StringBuilder();
			BY_NAME.forEach((name, value) -> {
				if (value instanceof UUID id) out.append("n\t").append(name).append('\t').append(id).append('\t')
						.append(NAME_AT.getOrDefault(name, 0L)).append('\n');
			});
			TEXTURES.forEach((id, t) -> out.append("t\t").append(id).append('\t').append(t[0]).append('\t')
					.append(t[1] == null ? "-" : t[1]).append('\t').append(t[2]).append('\n'));
			var file = store();
			java.nio.file.Files.createDirectories(file.getParent());
			var tmp = file.resolveSibling("faces.tsv.tmp");
			java.nio.file.Files.writeString(tmp, out);
			java.nio.file.Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
					java.nio.file.StandardCopyOption.ATOMIC_MOVE);
		} catch (Exception unwritable) {
			// Next session looks them up again; nothing to tell the player.
		}
	}

	/** The signed skin property of a fetched profile (value, signature), or null. */
	private static String[] texturesOf(GameProfile profile) {
		for (var property : profile.getProperties().get("textures")) return new String[] {property.value(), property.signature()};
		return null;
	}

	/** A profile carrying a stored skin property: the skin manager loads it straight from its disk cache. */
	private static GameProfile withTextures(UUID id, String name, String value, String signature) {
		GameProfile profile = new GameProfile(id, name); profile.getProperties().put("textures", new com.mojang.authlib.properties.Property("textures", value, signature)); return profile;
	}
	private static final Object NOBODY = new Object();
	private static final java.util.regex.Pattern MC_NAME = java.util.regex.Pattern.compile("[A-Za-z0-9_]{3,16}");
	private static final java.net.http.HttpClient HTTP = java.net.http.HttpClient.newBuilder()
			.connectTimeout(java.time.Duration.ofSeconds(5)).build();

	/**
	 * The face of a name seen in chat. Someone on this server comes from the player
	 * list; someone writing from another server of the network (relayed chat) is
	 * looked up by name once, the same way the game itself finds skins. A name with
	 * no account draws nothing.
	 */
	public static void drawByName(GuiGraphics g, String name, int x, int y, int size) {
		if (name == null) return;
		load();
		Minecraft mc = Minecraft.getInstance();
		if (mc.getConnection() != null) {
			var info = mc.getConnection().getPlayerInfo(name);
			if (info != null) {
				draw(g, info.getProfile().getId().toString(), name, x, y, size);
				return;
			}
		}
		if (!MC_NAME.matcher(name).matches()) return;
		String key = name.toLowerCase(java.util.Locale.ROOT);
		Object known = BY_NAME.get(key);
		if (known instanceof UUID id && System.currentTimeMillis() - NAME_AT.getOrDefault(key, 0L) < NAME_FRESH) {
			draw(g, id.toString(), name, x, y, size);
			return;
		}
		if (known == NOBODY) return;
		if (known == null || known instanceof UUID || known instanceof Long since && System.currentTimeMillis() - since > 300_000) {
			Object stale = known;
			BY_NAME.put(key, System.currentTimeMillis());
			var request = java.net.http.HttpRequest.newBuilder(
					java.net.URI.create("https://api.mojang.com/users/profiles/minecraft/" + key))
					.timeout(java.time.Duration.ofSeconds(8)).GET().build();
			HTTP.sendAsync(request, java.net.http.HttpResponse.BodyHandlers.ofString())
					.thenAccept(response -> {
						if (response.statusCode() == 200) {
							var match = java.util.regex.Pattern.compile("\"id\"\\s*:\\s*\"([0-9a-fA-F]{32})\"").matcher(response.body());
							BY_NAME.put(key, match.find() ? (Object) parse(match.group(1)) : NOBODY);
							NAME_AT.put(key, System.currentTimeMillis());
							save();
						} else if (response.statusCode() == 404 || response.statusCode() == 204) {
							BY_NAME.put(key, NOBODY);
						}
						// Anything else (rate limit, outage): leave the timestamp, try again in 5 min.
					})
					.exceptionally(offline -> null);
			// An old name still draws while it is checked again.
			if (stale instanceof UUID id) {
				BY_NAME.put(key, id);
				NAME_AT.put(key, System.currentTimeMillis() - NAME_FRESH + 300_000);
				draw(g, id.toString(), name, x, y, size);
				return;
			}
		}
		g.fill(x, y, x + size, y + size, 0xFF3A3A3A);
	}

	/** Draws the face, or a gap of the same size if it is not there yet. */
	public static void draw(GuiGraphics g, String uuid, String name, int x, int y, int size) {
		ResourceLocation skin = skin(uuid, name);
		if (skin == null) {
			g.fill(x, y, x + size, y + size, 0xFF3A3A3A);
			return;
		}
		PlayerFaceRenderer.draw(g, skin, x, y, size);
	}

	/**
	 * Accepts the UUID in both shapes, and this is the whole reason faces never
	 * showed up: the rest of the DM code keeps them <b>without dashes</b> (see
	 * {@code DirectMessages.cleanUuid}, 32 hex characters), while
	 * {@code UUID.fromString} only takes the dashed form and throws on the other
	 * one. The exception was caught, so every face silently fell back to the grey
	 * square and it looked like the skins were not loading.
	 */
	public static UUID parse(String value) {
		if (value == null) {
			return null;
		}
		String clean = value.replace("-", "").trim().toLowerCase();
		if (!clean.matches("[0-9a-f]{32}")) {
			return null;
		}
		return new UUID(Long.parseUnsignedLong(clean.substring(0, 16), 16),
				Long.parseUnsignedLong(clean.substring(16), 16));
	}

	private static ResourceLocation skin(String uuid, String name) {
		UUID id = parse(uuid);
		if (id == null) {
			return null;
		}
		Minecraft mc = Minecraft.getInstance();
		// If they are online, their skin is already loaded: no need to hit the network.
		if (mc.getConnection() != null) {
			var info = mc.getConnection().getPlayerInfo(id);
			if (info != null) {
				ResourceLocation texture = info.getSkin().texture();
				if (!defaultSkin(texture)) return texture;
			}
		}
		ResourceLocation known = CACHE.get(id);
		if (known != null) return known;
		load();
		long now = System.currentTimeMillis();
		ASKED.computeIfPresent(id, (key, asked) -> now - asked >= 30_000 ? null : asked);
		if (ASKED.putIfAbsent(id, now) == null) {
			// The WHOLE profile has to be fetched before asking for the skin. A
			// freshly built GameProfile carries no "textures" property, and without
			// it getOrLoad does not fail: it returns the DEFAULT skin. Exact symptom:
			// every face identical, in the brownish tone of the vanilla Steve/Alex,
			// instead of everyone's own skin.
			String[] stored = TEXTURES.get(id);
			boolean fresh = stored != null && System.currentTimeMillis() - Long.parseLong(stored[2]) < SKIN_FRESH;
			CompletableFuture
					.supplyAsync(() -> {
						if (fresh) return withTextures(id, name == null ? "" : name, stored[0], stored[1]);
						var result = mc.getMinecraftSessionService().fetchProfile(id, false);
						if (result == null) return stored != null ? withTextures(id, name == null ? "" : name, stored[0], stored[1]) : new GameProfile(id, name == null ? "" : name);
						String[] textures = texturesOf(result.profile());
						if (textures != null) {
							TEXTURES.put(id, new String[] {textures[0], textures[1], Long.toString(System.currentTimeMillis())});
							save();
						}
						return result.profile();
					}, Util.backgroundExecutor())
					.thenCompose(profile -> mc.getSkinManager().getOrLoad(profile))
					.thenAccept(playerSkin -> cacheSkin(id, playerSkin.texture()))
					.exceptionally(unavailable -> null);
			// The future is discarded on purpose: if it fails, the face stays as the
			// grey gap and there is nothing useful to tell the player.
		}
		return null;
	}
	private static boolean defaultSkin(ResourceLocation texture) {
		return "minecraft".equals(texture.getNamespace()) &&
			(texture.getPath().startsWith("textures/entity/player/")
			 || texture.getPath().equals("textures/entity/steve.png")
			 || texture.getPath().equals("textures/entity/alex.png"));
	}
	private static void cacheSkin(UUID id, ResourceLocation texture) {
		if (!defaultSkin(texture)) CACHE.put(id, texture);
	}
}
