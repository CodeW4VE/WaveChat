package xyz.w4ve.wavemotes.client.update;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.NetDiagnostics;
import xyz.w4ve.wavemotes.client.WaveHttp;
import xyz.w4ve.wavemotes.client.WaveMotesConfig;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Warning that there is a new version of the mod, and installing it if the
 * player wants it.
 *
 * <p><b>Why it does not update itself:</b> Fabric loads the jars when the game
 * starts and there is no way to swap them hot. The only honest thing to do is
 * leave the new jar in {@code mods/}, disable the old one and say a restart is
 * needed. That is why the download is a button and not something that happens
 * behind your back.
 *
 * <p><b>Where the truth comes from:</b> a JSON published next to the downloads,
 * with one entry per Minecraft version:
 *
 * <pre>{@code
 * {
 * "1.21":   { "version": "3.5.0", "url": "https://mine.w4ve.xyz/dl/wavechat-3.5.0+1.21.jar",
 * "sha256": "…", "minimum": "3.4.0" },
 * "1.21.4": { "version": "3.5.0", "url": "…" }
 * }
 * }</pre>
 *
 * <p>{@code minimum} is the version below which the mod is considered
 * incompatible with what the bot sends. If the player is below it, the warning
 * is insistent; kicking them off the server only happens if they left that on in
 * the config, because one badly published JSON would kick everybody at once.
 *
 * <p><b>The command asks again:</b> {@code /wc update} does not trust what the
 * startup check left behind, it fetches the JSON again. It used to install only
 * what had already been detected, so if that single check failed (kades,
 * 2026-08-13: 3.5.0 against a published 3.8.0) the command answered "No update
 * pending" and the player was left convinced they were up to date. A command
 * typed by hand has to go and look, and it has to say which of the two things
 * happened: that you are on the latest, or that it could not be checked and why.
 */
public final class VersionCheck {
	private VersionCheck() {}

	private static final SystemToast.SystemToastId TOAST = new SystemToast.SystemToastId(10_000L);
	/** Deduplicates join checks; a periodic check runs every ten minutes. */
	private static final java.util.Set<String> CHECKED = java.util.concurrent.ConcurrentHashMap.newKeySet();
	private static final AtomicBoolean DOWNLOADING = new AtomicBoolean();

	private static volatile Release latest;
    private static long nextCheck;
    private static final java.util.Map<String,String> ANNOUNCED=new java.util.concurrent.ConcurrentHashMap<>();
    public static boolean updateAvailable(){return latest!=null&&compare(installed(),latest.version())<0;}
    public static void tick(Minecraft mc){
        if(mc.player!=null&&mc.getConnection()!=null&&System.currentTimeMillis()>=nextCheck&&xyz.w4ve.wavemotes.client.WaveChatScope.active()){
            CHECKED.remove(updateUrl());onJoin();
        }
    }
    public static void registerButton(){
        // Jars earlier updates left as .disabled (up to 5.0.5 they were renamed, not deleted).
        Thread sweep=new Thread(OldJars::sweep,"WaveChat old jars");
        sweep.setDaemon(true);
        sweep.start();
        net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register((mc,screen,w,h)->{
            if(screen instanceof net.minecraft.client.gui.screens.PauseScreen&&updateAvailable())
                net.fabricmc.fabric.api.client.screen.v1.Screens.getButtons(screen).add(net.minecraft.client.gui.components.Button.builder(
                    Component.translatable("wavechat.update.button"),button->run()).bounds(w-144,h-74,140,20).build());
        });
    }

	/** What the JSON says for this Minecraft version. */
	public record Release(String version, String url, String sha256, String minimum, String summaryEn, String summaryEs) {}

	/** The version this jar carries, according to the Fabric metadata. */
	public static String installed() {
		return FabricLoader.getInstance().getModContainer(WaveMotes.MOD_ID)
				.map(c -> c.getMetadata().getVersion().getFriendlyString())
				.orElse("0.0.0");
	}

	private static String minecraftVersion() {
		return FabricLoader.getInstance().getModContainer("minecraft")
				.map(c -> c.getMetadata().getVersion().getFriendlyString())
				.orElse("");
	}

	/** Called on joining a server. It blocks nothing: everything runs on another thread. */
	public static void onJoin() {
        nextCheck=System.currentTimeMillis()+10*60_000L;
		WaveMotesConfig cfg = WaveMotesConfig.get();
		if (!cfg.updateCheckEnabled) {
			return;
		}
        if(!xyz.w4ve.wavemotes.client.WaveChatScope.active())return;
        String url=updateUrl();
        if(url==null||url.isBlank())return;
        if(!CHECKED.add(url))return;
        Object connection=Minecraft.getInstance().getConnection();
		CompletableFuture.runAsync(() -> {
			try {
				Release release = fetch(url);
                if(Minecraft.getInstance().getConnection()!=connection||!url.equals(updateUrl()))return;
				latest = release;
				String have = installed();
				if (compare(have, release.version()) >= 0) {
					return;
				}
				boolean tooOld = release.minimum() != null
						&& compare(have, release.minimum()) < 0;
				Minecraft.getInstance().execute(() -> {
                    if(Minecraft.getInstance().getConnection()==connection && url.equals(updateUrl())&&!release.version().equals(ANNOUNCED.put(url,release.version())))announce(release,tooOld);
                });
			} catch (Exception e) {
				// No connection or JSON down: the mod works the same, it does not make a fuss.
				// But the check is treated as not done, so the next join retries it instead of
				// taking a whole session of silence as good news.
				CHECKED.remove(url);
				WaveMotes.LOGGER.warn("[WaveChat] could not check the version: {}", e.toString());
				NetDiagnostics.report(url, e);
			}
		});
	}

	/** The JSON from the config, or ours if it is empty. */
	private static String updateUrl() {
		String url = xyz.w4ve.wavemotes.client.hub.Hubs.updates();
		return url == null ? "" : url;
	}

	/**
	 * What is published for this Minecraft version. Throws with the reason if it
	 * cannot be known: the command shows it, and "could not check" is only useful
	 * if it comes with the why.
	 */
	private static Release fetch(String url) throws Exception {
		HttpRequest request = HttpRequest.newBuilder(URI.create(url))
				.timeout(Duration.ofSeconds(10))
				.header("User-Agent", "WaveChat/" + installed())
				.GET()
				.build();
		HttpResponse<String> response = WaveHttp.sendFollowing(request, HttpResponse.BodyHandlers.ofString());
		if (response.statusCode() != 200) {
			throw new IllegalStateException("HTTP " + response.statusCode() + " en " + url);
		}
		return parse(response.body(), minecraftVersion());
	}

	/**
	 * The already downloaded JSON turned into a {@link Release}. Kept apart from
	 * the HTTP so it can be checked outside the game (see {@code tools/UpdateCheck.java}).
	 */
	public static Release parse(String body, String mcVersion) {
		JsonElement parsed;
		try {
			parsed = JsonParser.parseString(body);
		} catch (Exception e) {
			throw new IllegalStateException("the versions JSON does not make sense");
		}
		if (parsed == null || !parsed.isJsonObject()) {
			throw new IllegalStateException("the versions JSON does not make sense");
		}
		JsonElement entry = parsed.getAsJsonObject().get(mcVersion);
		if (entry == null || !entry.isJsonObject()) {
			throw new IllegalStateException("there is no build for Minecraft " + mcVersion);
		}
		JsonObject o = entry.getAsJsonObject();
		String version = str(o, "version");
		String jar = str(o, "url");
		if (version == null || jar == null || !jar.startsWith("https://")) {
			throw new IllegalStateException("the entry for " + mcVersion
					+ " is incomplete or does not point to https");
		}
		// The version ends up in a file name and the jar ends up running: neither is
		// taken on faith.
		if (!version.matches("[0-9]{1,5}(\\.[0-9]{1,5}){1,3}(-[A-Za-z0-9.]{1,20})?")) {
			throw new IllegalStateException("the entry for " + mcVersion + " has a version that is not one");
		}
		String sha256 = str(o, "sha256");
		if (sha256 == null || !sha256.trim().matches("[0-9a-fA-F]{64}")) {
			throw new IllegalStateException("the entry for " + mcVersion + " has no fingerprint (sha256)");
		}
		return new Release(version, jar, sha256, str(o, "minimum"),
				str(o, "summary_en"), str(o, "summary_es"));
	}

	private static String str(JsonObject o, String key) {
		return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : null;
	}

	private static void announce(Release release, boolean tooOld) {
		Minecraft mc = Minecraft.getInstance();
		SystemToast.addOrUpdate(mc.getToasts(), TOAST,
				Component.translatable("wavechat.update.title"),
				Component.translatable("wavechat.update.available", release.version()));
		Component line = Component.translatable(
						tooOld ? "wavechat.update.required" : "wavechat.update.available",
						release.version())
				.copy()
				.withStyle(tooOld ? ChatFormatting.RED : ChatFormatting.YELLOW)
				.append(Component.literal(" "))
				.append(Component.translatable("wavechat.update.click")
						.withStyle(Style.EMPTY
								.withColor(ChatFormatting.AQUA)
								.withUnderlined(true)
								.withClickEvent(new ClickEvent(
										ClickEvent.Action.RUN_COMMAND, "/wc update"))));
		mc.gui.getChat().addMessage(line);
		String summary = mc.getLanguageManager().getSelected().startsWith("es")
				&& release.summaryEs() != null ? release.summaryEs() : release.summaryEn();
		if (summary != null && !summary.isBlank()) {
			mc.gui.getChat().addMessage(Component.literal(summary));
		}
		if (tooOld && WaveMotesConfig.get().updateBlockOutdated && mc.getConnection() != null) {
			mc.getConnection().getConnection().disconnect(
					Component.translatable("wavechat.update.kicked", release.version()));
		}
	}

	/**
	 * {@code /wc update}: asks for the JSON again and acts on what it says. It does
	 * not look at whether the startup check found anything, because the case that
	 * matters is exactly the one where that check never happened.
	 */
	public static void run() {
		if (!DOWNLOADING.compareAndSet(false, true)) {
			chat(Component.translatable("wavechat.update.busy"));
			return;
		}
		chat(Component.translatable("wavechat.update.checking"));
		String url = updateUrl();
		CompletableFuture.runAsync(() -> {
			Release release;
			try {
				release = fetch(url);
				latest = release;
			} catch (Exception e) {
				WaveMotes.LOGGER.warn("[WaveChat] could not check the version: {}", e.toString());
				NetDiagnostics.report(url, e);
				DOWNLOADING.set(false);
				chat(Component.translatable("wavechat.update.check_failed", reason(e))
						.copy().withStyle(ChatFormatting.RED));
				return;
			}
			if (compare(installed(), release.version()) >= 0) {
				DOWNLOADING.set(false);
				chat(Component.translatable("wavechat.update.current", installed())
						.copy().withStyle(ChatFormatting.GREEN));
				return;
			}
			chat(Component.translatable("wavechat.update.downloading", release.version()));
			install(release);
		});
	}

	/** What the player is shown of an exception, without the class name. */
	private static String reason(Throwable e) {
		String message = e.getMessage();
		return message == null || message.isBlank() ? e.getClass().getSimpleName() : message;
	}

	/** One line in chat, whatever thread it comes from. */
	private static void chat(Component line) {
		Minecraft mc = Minecraft.getInstance();
		mc.execute(() -> mc.gui.getChat().addMessage(line));
	}

	/**
	 * Leaves the new jar in {@code mods/} and deletes the one running now. No other
	 * file of the player is touched, and if the hash does not match nothing is
	 * installed. We get here with {@link #DOWNLOADING} already taken.
	 */
	private static void install(Release release) {
		Minecraft mc = Minecraft.getInstance();
		CompletableFuture.runAsync(() -> {
			try {
				byte[] jar = download(release.url());
				if (!sha256(jar).equalsIgnoreCase(release.sha256().trim())) {
					throw new IllegalStateException("the jar sha256 does not match");
				}
				Path mods = FabricLoader.getInstance().getGameDir().resolve("mods");
				Files.createDirectories(mods);
				String name = "wavechat-" + release.version() + "+" + minecraftVersion() + ".jar";
				Path target = mods.resolve(name);
				Path part = mods.resolve(name + ".part");
				Files.write(part, jar);
				Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
				if (!OldJars.removeRunning(target)) {
					String old = runningJarName();
					WaveMotes.LOGGER.warn("[WaveChat] the old jar is still in mods/ ({})", old);
					mc.execute(() -> mc.gui.getChat().addMessage(
							Component.translatable("wavechat.update.remove_old", old)));
				}
				mc.execute(() -> mc.gui.getChat().addMessage(
						Component.translatable("wavechat.update.installed", release.version())
								.copy().withStyle(ChatFormatting.GREEN)));
			} catch (Exception e) {
				WaveMotes.LOGGER.warn("[WaveChat] could not install the update: {}",
						e.toString());
				NetDiagnostics.report(release.url(), e);
				mc.execute(() -> mc.gui.getChat().addMessage(
						Component.translatable("wavechat.update.failed", reason(e))
								.copy().withStyle(ChatFormatting.RED)));
			} finally {
				DOWNLOADING.set(false);
			}
		});
	}

	private static byte[] download(String url) throws Exception {
		HttpRequest request = HttpRequest.newBuilder(URI.create(url))
				.timeout(Duration.ofMinutes(2))
				.header("User-Agent", "WaveChat/" + installed())
				.GET()
				.build();
		HttpResponse<byte[]> response = WaveHttp.sendFollowing(request, HttpResponse.BodyHandlers.ofByteArray());
		if (response.statusCode() != 200) {
			throw new IllegalStateException("HTTP " + response.statusCode());
		}
		return response.body();
	}

	private static String runningJarName() {
		Path jar = OldJars.runningJar();
		return jar == null ? "wavechat" : jar.getFileName().toString();
	}

	/** For the test bench: the same sweep the game does on start. */
	public static int sweepOldJars() {
		return OldJars.sweep();
	}

	private static String sha256(byte[] data) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
	}

	/**
	 * Compares "3.4.1" against "3.10.0" by numbers and not as text, which would say
	 * 3.4.1 is the bigger one. Anything after a hyphen is ignored.
	 */
	public static int compare(String a, String b) {
		String[] left = clean(a).split("\\.");
		String[] right = clean(b).split("\\.");
		for (int i = 0; i < Math.max(left.length, right.length); i++) {
			int l = part(left, i);
			int r = part(right, i);
			if (l != r) {
				return Integer.compare(l, r);
			}
		}
		return 0;
	}

	private static String clean(String version) {
		String v = version == null ? "" : version.toLowerCase(Locale.ROOT).trim();
		int cut = v.indexOf('+');
		if (cut >= 0) {
			v = v.substring(0, cut);
		}
		cut = v.indexOf('-');
		return cut >= 0 ? v.substring(0, cut) : v;
	}

	private static int part(String[] parts, int i) {
		if (i >= parts.length) {
			return 0;
		}
		try {
			return Integer.parseInt(parts[i].replaceAll("\\D", "").isEmpty()
					? "0" : parts[i].replaceAll("\\D", ""));
		} catch (NumberFormatException e) {
			return 0;
		}
	}
}
