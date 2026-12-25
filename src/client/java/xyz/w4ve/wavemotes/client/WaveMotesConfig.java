package xyz.w4ve.wavemotes.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import net.fabricmc.loader.api.FabricLoader;

import xyz.w4ve.wavemotes.WaveMotes;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.Map;
import java.util.TreeMap;

/**
 * Mod configuration, persisted in {@code config/wavechat.json}.
 * No external dependencies: just Gson (already shipped with Minecraft) + the
 * Fabric Loader API to locate the config folder. This keeps the "one single
 * jar you install and it works".
 */
public final class WaveMotesConfig {
	/** Independent message history and vanilla-style viewport. */
	public boolean ownChatEnabled = true;
	/** Chat background only behind each message, with a thin bar on the left (Hugo). */
	public boolean chatCompact = false;
	/** A blank row when the next message is from somebody else, like Discord. */
	public boolean chatGroupSpacing = true;
	/** A gap between every message, not only when someone else starts talking. */
	public boolean chatSpaceAll = false;
	/** Small HH:mm in the corner of each message; hides Tweakeroo's [HH:mm:ss] prefix. */
	public boolean chatTimestamps = false;
	/** New messages slide in from the left edge. */
	public boolean chatSlideIn = false;
	/** The sender's face before the message. Off by itself while Chat Heads is installed. */
	public boolean chatFaces = false;
    public String musicSearchEngine = "AUTO";
	// The addresses from before a server could say where its WaveChat is.
	// They are the fallback now, and they all live in one file: see Preset.
	private static final String DEFAULT_MANIFEST_URL = Preset.MANIFEST_URL;
	private static final String DEFAULT_MEDIA_URL = Preset.MEDIA_URL;
	public static final String DEFAULT_MUSIC_URL = Preset.MUSIC_URL;
	private static final String DEFAULT_UPLOAD_URL = Preset.UPLOAD_URL;
	private static final String DEFAULT_UPDATE_URL = Preset.UPDATE_URL;
	public static final String DEFAULT_NOTIFICATION_SOUND = "minecraft:block.note_block.pling";
	public static final int DEFAULT_NOTIFICATION_SEMITONE = 3;
	public static final int DEFAULT_NOTIFICATION_VOLUME = 80;

	/** For the "Reset" button on the settings screen. */
	public static String defaultMediaUrl() {
		return DEFAULT_MEDIA_URL;
	}

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path PATH = WaveChatPaths.config();

	/**
	 * Where the mod works: {@code listed} (only the ones in
	 * {@link #enabledServers}) or {@code everywhere}. See {@link WaveChatScope}.
	 */
	public String serverScope = WaveChatScope.SCOPE_LISTED;
	/** Servers where the mod turns on. Editable from {@code /wc}. */
	public Set<String> enabledServers = WaveChatScope.defaultServers();
	/** Servers where turning it on was already offered: the hint shows up once. */
	public Set<String> promptedServers = new TreeSet<>();

	/** Own embedded emotes (the MineWave ones). Always rendered. */
	public boolean builtinEmotesEnabled = true;
	/**
	 * Native Discord emojis ({@code :sob:} -&gt; 😭): ALL of them at once.
	 *
	 * <p>OFF by default <b>on purpose</b>, and it stays that way: there are almost
	 * two thousand of them and the {@code :} popup is where people look for the
	 * MineWave emotes. Whoever wants them turns them on here, or grabs them from
	 * the Discord tab in the picker. Turning them on by default was requested
	 * (sinedka, 2026-08-13) and turned down.
	 */
	public boolean discordNativeEnabled = false;
	/** Emojis de Discord sueltos activados a mano (ej. solo "skull"). */
	public Set<String> enabledNativeEmotes = new TreeSet<>();
	/** Emotes externos guardados con click derecho: nombre -> id.gif/id.png. */
	public Map<String, String> savedExternalEmotes = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
	/** "Live" sync: download new server emotes without updating the jar. */
	public boolean dynamicEmotesEnabled = true;
	/** Emote manifest endpoint (published by the MineWave bot). */
	public String manifestUrl = DEFAULT_MANIFEST_URL;

	/**
	 * The WaveChat of each server, by host: {@code "play.example.com" ->
	 * "https://chat.example.com"}.
	 *
	 * <p>This is what ends the mod only ever being able to talk to one server
	 * in the world. Normally nobody fills it in: the server's own DNS says
	 * where its hub is (a TXT record at {@code _wavechat.<host>}) and
	 * {@code HubDirectory} finds it on join. This map is for the case DNS
	 * cannot cover: a bare IP, or somebody who does not control the name.
	 *
	 * <p>The five addresses below stay as the fallback, so an install from
	 * before this existed keeps working exactly as it did.
	 */
	public Map<String, String> hubs = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

	// --- Chat media (images and GIFs coming in from Discord) ---

	// --- Sending images from the game ---

	/** Permitir mandar imagenes al chat (Ctrl+V, arrastrar, panel de capturas). */
	public boolean uploadEnabled = true;
	/** Where they are uploaded. The backend verifies the session against Mojang. */
	public String uploadUrl = DEFAULT_UPLOAD_URL;

	// --- Avisos de version ---

	/** Check for a new version of the mod on join. */
	public boolean updateCheckEnabled = true;
	/** JSON with the latest version per Minecraft version. */
	public String updateUrl = DEFAULT_UPDATE_URL;
	/**
	 * Leave the server if the jar is older than the published {@code minimum}.
	 * OFF by default on purpose: one badly uploaded JSON would kick everybody at once.
	 */
	public boolean updateBlockOutdated = false;

	/** Animate the animated emotes in chat (otherwise the first frame is shown). */
	public boolean animatedEmotesEnabled = true;
	/** Draw chat images instead of the text token. */
	public boolean chatMediaEnabled = true;
	/** Fill in <item>/<entity>/<player:Nick> on send and paint the mentions. */
	public boolean richTagsEnabled = true;
	/** Lines other people write, translated under them when the community's hub can. */
	public boolean autoTranslate = false;
	/** The language what the player writes goes out in ({@code en}, {@code es}, {@code pt}); empty sends it as typed. */
	public String outgoingTranslate = "";
	/**
	 * Make chat URLs clickable: {@code all}, {@code minewave} or {@code off}.
	 * Vanilla chat does not detect links, so whatever comes through the Discord
	 * bridge is dead text. On for every server by default: if it only worked on
	 * MineWave, it would look broken everywhere else. The click always asks for
	 * confirmation (see {@code ChatLinks}).
	 */
	public String chatLinksMode = "all";
	/** Play alerts outside the Minecraft mixer, even with Master at 0. */
	public boolean notificationSoundAlwaysAudible = false;
	/** Evento de sonido cargado (vanilla, mod o resource pack) usado para avisos. */
	public String notificationSoundId = DEFAULT_NOTIFICATION_SOUND;
	/** Desplazamiento de tono, en semitonos (-12 a +12). */
	public int notificationSoundSemitone = DEFAULT_NOTIFICATION_SEMITONE;
	/** Own volume for the alert, independent of everything else. */
	public int notificationSoundVolume = DEFAULT_NOTIFICATION_VOLUME;
	/** Allow opening chat with T or / from the inventory. OFF by default. */
	public boolean chatFromInventory = false;
	/**
	 * Keep chat when a proxy (Velocity, BungeeCord) moves you to another of its servers.
	 * Vanilla empties it there because the switch goes through the configuration
	 * phase; Hugo asked to keep it (17-dic). A real disconnect still clears it.
	 */
	public boolean keepChatOnServerSwitch = true;
	/** Turn :name: into the emote when confirming a sign or a book. */
	public boolean signEmotesEnabled = true;
	/** Offer to send the screenshot to chat right after pressing F2. */
	@Deprecated
	public boolean shotPromptEnabled = true;
	/** auto = hide if Essential is loaded; wavechat = force; off = hide. */
	public String screenshotUiMode = null;
	/**
	 * Where the shelf with the latest screenshots shows up: {@code always} (chat
	 * and pause menu), {@code pause} (menu only) or {@code off}.
	 *
	 * <p>It exists because those are three 160x90 cards and with a large GUI that
	 * eats half the screen when chat opens (Hugo and knuj, 2026-08-13). The default
	 * does not change: anyone who does not find it annoying never notices a thing.
	 */
	public String shelfMode = null;
	/**
	 * Where they are downloaded from. Only ids are requested from here: chat never
	 * sends a URL.
	 */
	public String mediaBaseUrl = DEFAULT_MEDIA_URL;
	/**
	 * Where tracks are prepared and downloaded from. The same base serves both:
	 * {@code resolve} asks the server to get a link ready, and the id of what it
	 * answers is then fetched as a plain file.
	 */
	public String musicBaseUrl = DEFAULT_MUSIC_URL;
	/**
	 * Where yt-dlp is, if it is not somewhere obvious. Empty means "look for it".
	 *
	 * <p>It is needed to bring in a song nobody has added yet, because YouTube
	 * refuses the server's address and accepts a home connection. Without it you
	 * can still listen to everything already added.
	 */
	public String ytdlpPath = "";
	/**
	 * Whether this computer downloads songs YouTube refused to somebody else on
	 * the server: "yes", "no", or "ask" until the player has answered. Nothing is
	 * downloaded for others unless the answer was yes.
	 */
	public String musicHelpOthers = "ask";
	/** Whether the record in the corner is drawn at all. */
	public boolean musicHudEnabled = true;
	/** Where it sits, as a fraction of the window so it survives a resize. */
	// Not zero: flush against the corner looks like a mistake. These land it about
	// six pixels in, which is where it has always been.
	public double musicHudX = 0.005;
	public double musicHudY = 0.012;
	/** How solid it is, 20 to 100 (%). */
	public int musicHudOpacity = 100;
	/**
	 * Whether the one line telling you the record can be moved has been said.
	 *
	 * <p>Said once, the first time music ever plays, and never again: a button
	 * labelled "Move record" three screens away is not something anybody finds
	 * while a song is playing, and a tooltip only helps whoever already pointed
	 * at it.
	 */
	public boolean musicHudHintShown = false;
	/** Scale chosen by the player, 50 to 200 (%). */
	public int mediaScalePercent = 100;
	/** Cap on how many chat lines one image may take up. */
	public int mediaMaxLines = 10;
	/** Tamaño/ocultación persistente por id: {@code ancho x alto} o {@code hidden}. */
	public Map<String, String> mediaImageOverrides = new TreeMap<>();
	/** How many images to keep loaded (the oldest ones are released). */
	public int mediaCacheSize = 60;
	/** Video memory cap for the chat images. */
	public int mediaCacheMb = 192;
	/** Presupuesto de un GIF, sumando todos sus cuadros. */
	public double mediaMaxMegapixels = 4.0;
	/** Tope de descarga por archivo. */
	public int mediaMaxKb = 8192;
	/** Maximum side when decoding; anything above is scaled down. */
	public int mediaMaxPixels = 1280;
	/** Cap on GIF frames (the extra ones are dropped). */
	public int mediaMaxFrames = 120;

	private static WaveMotesConfig instance;

	public static WaveMotesConfig get() {
		if (instance == null) {
			load();
		}
		return instance;
	}

	/** Our own version JSON, for when the one in the config was left blank. */
	public static String defaultUpdateUrl() {
		return DEFAULT_UPDATE_URL;
	}

	public static void load() {
		try {
			if (Files.exists(PATH)) {
				try (Reader r = Files.newBufferedReader(PATH, StandardCharsets.UTF_8)) {
					WaveMotesConfig c = GSON.fromJson(r, WaveMotesConfig.class);
					instance = (c != null) ? c : new WaveMotesConfig();
				}
			} else {
				instance = new WaveMotesConfig();
				instance.save();
			}
		} catch (Exception e) {
			WaveMotes.LOGGER.error("[WaveChat] could not read the config, using defaults", e);
			instance = new WaveMotesConfig();
		}
		if (instance.enabledNativeEmotes == null) {
			instance.enabledNativeEmotes = new TreeSet<>();
		}
		if (instance.savedExternalEmotes == null) {
			instance.savedExternalEmotes = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
		} else if (!(instance.savedExternalEmotes instanceof TreeMap)) {
			Map<String, String> saved = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
			saved.putAll(instance.savedExternalEmotes);
			instance.savedExternalEmotes = saved;
		}
		if (instance.manifestUrl == null || instance.manifestUrl.isBlank()) {
			instance.manifestUrl = DEFAULT_MANIFEST_URL;
		}
		// Old config (without the media keys) or out-of-range values: back to default.
		if (instance.musicBaseUrl == null || instance.musicBaseUrl.isBlank()) {
			instance.musicBaseUrl = DEFAULT_MUSIC_URL;
		}
		if (instance.mediaBaseUrl == null || instance.mediaBaseUrl.isBlank()) {
			instance.mediaBaseUrl = DEFAULT_MEDIA_URL;
		}
		if (instance.mediaScalePercent < 50 || instance.mediaScalePercent > 200) {
			instance.mediaScalePercent = 100;
		}
		if (instance.mediaMaxLines < 1) {
			instance.mediaMaxLines = 10;
		}
		if (instance.mediaImageOverrides == null) {
			instance.mediaImageOverrides = new TreeMap<>();
		} else if (!(instance.mediaImageOverrides instanceof TreeMap)) {
			Map<String, String> overrides = new TreeMap<>();
			instance.mediaImageOverrides.forEach((id, value) -> {
				if (id != null && value != null) overrides.put(id, value);
			});
			instance.mediaImageOverrides = overrides;
		}
		if (instance.mediaCacheSize < 4) {
			instance.mediaCacheSize = 60;
		}
		if (instance.mediaMaxKb < 64) {
			instance.mediaMaxKb = 8192;
		}
		if (instance.mediaMaxPixels < 16) {
			instance.mediaMaxPixels = 1280;
		}
		if (instance.mediaMaxFrames < 1) {
			instance.mediaMaxFrames = 120;
		}
		if (instance.mediaCacheMb < 16) {
			instance.mediaCacheMb = 192;
		}
		if (instance.mediaMaxMegapixels < 0.25) {
			instance.mediaMaxMegapixels = 4.0;
		}
		if (instance.notificationSoundId == null
				|| net.minecraft.resources.ResourceLocation.tryParse(
						instance.notificationSoundId) == null) {
			instance.notificationSoundId = DEFAULT_NOTIFICATION_SOUND;
		}
		instance.notificationSoundSemitone = Math.max(-12,
				Math.min(12, instance.notificationSoundSemitone));
		instance.notificationSoundVolume = Math.max(0,
				Math.min(100, instance.notificationSoundVolume));
		// Migration of the old boolean: On becomes the automatic compatibility mode and
		// Off stays off. That way an update never re-enables what somebody turned off.
		if (instance.screenshotUiMode == null) {
			instance.screenshotUiMode = instance.shotPromptEnabled ? "auto" : "off";
		}
		if (!Set.of("auto", "wavechat", "off").contains(instance.screenshotUiMode)) {
			instance.screenshotUiMode = "auto";
		}
		if (instance.chatLinksMode == null
				|| !Set.of("all", "minewave", "off").contains(instance.chatLinksMode)) {
			instance.chatLinksMode = "all";
		}
		// Per-server scope (3.8.0). The old config does not carry it, and there the
		// default MUST apply: it is the new behaviour we want for everybody.
		if (instance.serverScope == null
				|| !Set.of(WaveChatScope.SCOPE_LISTED, WaveChatScope.SCOPE_EVERYWHERE)
						.contains(instance.serverScope)) {
			instance.serverScope = WaveChatScope.SCOPE_LISTED;
		}
		if (instance.promptedServers == null) {
			instance.promptedServers = new TreeSet<>();
		}
		if (instance.enabledServers == null) {
			instance.enabledServers = WaveChatScope.defaultServers();
		} else {
			// The MineWave ones are always put back: removing them by hand would turn the
			// mod off exactly where it makes sense, with no way back short of editing the JSON.
			instance.enabledServers.addAll(WaveChatScope.defaultServers());
		}
		// The shelf never existed as a setting: the old config stays as it was.
		if (instance.shelfMode == null
				|| !Set.of("always", "pause", "off").contains(instance.shelfMode)) {
			instance.shelfMode = "always";
		}
	}

	/** Si WaveChat debe mostrar su toast, bandeja y acceso Pictures. */
	public boolean screenshotUiEnabled() {
		if (!uploadEnabled || "off".equals(screenshotUiMode) || !WaveChatScope.active()) {
			return false;
		}
		if ("wavechat".equals(screenshotUiMode)) {
			return true;
		}
		return !essentialLoaded();
	}

	/** Essential oficial, no EssentialAddons ni EssentialClient de Carpet. */
	public static boolean essentialLoaded() {
		try {
			FabricLoader loader = FabricLoader.getInstance();
			return loader.isModLoaded("essential") || loader.isModLoaded("essential-container");
		} catch (Throwable ignored) {
			return false;
		}
	}

	public void save() {
		try {
			Files.createDirectories(PATH.getParent());
			try (Writer w = Files.newBufferedWriter(PATH, StandardCharsets.UTF_8)) {
				GSON.toJson(this, w);
			}
		} catch (Exception e) {
			WaveMotes.LOGGER.error("[WaveChat] could not save the config", e);
		}
	}
}
