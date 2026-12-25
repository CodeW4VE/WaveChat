package xyz.w4ve.wavemotes.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.media.AnimatedEmotes;
import xyz.w4ve.wavemotes.client.media.DecodedMedia;
import xyz.w4ve.wavemotes.client.media.MediaDecoder;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;

/** Community manifests and textures, installed directly in the font renderer.
 * Network and decoding never block joining or the render thread. A new join
 * cancels the old download, and delayed results cannot replace another guild.
 */
public final class EmoteSync {
    private EmoteSync() {}
    private static final int MAX_FILE = 8 * 1024 * 1024;
    private static final long MAX_DECODED = 128L * 1024 * 1024;
    private static final AtomicLong GENERATION = new AtomicLong();
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "WaveChat-EmoteSync"); thread.setDaemon(true); return thread;
    });
    private static Future<?> task;
    private static volatile String currentKey = "", installedVersion = "";
    private static Path dynRoot() { return WaveChatPaths.root().resolve("dynamic"); }
    static Path dynDirFor(String key) { return key.isEmpty() ? dynRoot() : dynRoot().resolve(key); }

    public static String keyFor(String address) {
        if (address == null || address.isBlank()) return "";
        String host;
        try { host = URI.create(address).getHost(); } catch (RuntimeException invalid) { host = null; }
        if (host == null || host.isBlank()) host = "server";
        String safe = host.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9.-]", "-")
                .replace("..", "--");
        return safe + "-" + digest(address.getBytes(StandardCharsets.UTF_8)).substring(0, 8);
    }
    private static String digest(byte[] data) {
        try { return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(data)); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    /** Compatibility with old callers; dynamic packs are no longer registered. */
    public static Path packDir() { return dynDirFor(currentKey).resolve("pack"); }
    public static boolean hasCachedPack() { return false; }

    public static void init() {
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT
                .register((handler, client) -> clear());
        // A saved guild is useful offline at the title screen. Every join clears
        // it before selecting another community, even when that guild is empty.
        if (!WaveMotesConfig.get().dynamicEmotesEnabled) return;
        try {
            Path last = dynRoot().resolve("last.txt");
            String key = Files.isRegularFile(last) ? Files.readString(last).trim() : "";
            if (!key.matches("[a-z0-9.-]+-[0-9a-f]{8}") || key.contains("..")) return;
            long generation = GENERATION.get();
            WORKER.submit(() -> {
                try { cached(key, generation); }
                catch (Exception invalid) { WaveMotes.LOGGER.debug("[WaveChat] cached emotes unavailable: {}", invalid.toString()); }
            });
        } catch (Exception ignored) { }
    }

    public static void onJoin() {
        if (WaveMotesConfig.get().dynamicEmotesEnabled && WaveChatScope.active()) startAsync();
        else clear();
    }
    public static void syncNow() {
        if (WaveMotesConfig.get().dynamicEmotesEnabled) startAsync();
    }
    private static synchronized void clear() {
        long generation = GENERATION.incrementAndGet();
        if (task != null) task.cancel(true);
        Minecraft.getInstance().execute(() -> {
            if (generation != GENERATION.get()) return;
            currentKey = ""; installedVersion = "";
            LiveEmoteGlyphs.install("", Map.of());
            EmoteCatalog.replaceCommunity(Map.of());
            AnimatedEmotes.clear();
        });
    }
    private static void startAsync() { request(xyz.w4ve.wavemotes.client.hub.Hubs.emotes()); }

    private static synchronized void request(String url) {
        if (url == null || url.isBlank()) { clear(); return; }
        String key = keyFor(url);
        long generation = GENERATION.incrementAndGet();
        if (task != null) task.cancel(true);
        Minecraft.getInstance().execute(() -> {
            if (generation != GENERATION.get() || key.equals(currentKey)) return;
            currentKey = key; installedVersion = "";
            LiveEmoteGlyphs.install(key, Map.of());
            EmoteCatalog.replaceCommunity(Map.of());
            AnimatedEmotes.clear();
        });
        task = WORKER.submit(() -> {
            try {
                cached(key, generation);
                refresh(url, key, generation);
            } catch (Exception error) {
                if (generation == GENERATION.get()) {
                    NetDiagnostics.report(url, error);
                    WaveMotes.LOGGER.warn("[WaveChat] emote sync failed (keeping this community's cache): {}", error.toString());
                }
            }
        });
    }
    private static void check(long generation) throws InterruptedException {
        if (Thread.currentThread().isInterrupted() || generation != GENERATION.get())
            throw new InterruptedException("community changed");
    }
    private static void cached(String key, long generation) throws Exception {
        Path manifest = dynDirFor(key).resolve("manifest.json");
        if (Files.isRegularFile(manifest)) prepare(Files.readString(manifest), key, generation);
    }

    private static void refresh(String url, String key, long generation) throws Exception {
        check(generation);
        URI manifest = URI.create(url);
        if (!("https".equals(manifest.getScheme()) || "http".equals(manifest.getScheme()))
                || manifest.getHost() == null || manifest.getUserInfo() != null) throw new IllegalArgumentException("invalid manifest URL");
        String bust = (url.contains("?") ? "&" : "?") + "t=" + System.currentTimeMillis();
        String body = new String(fetch(URI.create(url + bust), 2 * 1024 * 1024), StandardCharsets.UTF_8);
        JsonObject root = JsonParser.parseString(body).getAsJsonObject();
        JsonArray entries = validate(root);
        Path home = dynDirFor(key);
        Files.createDirectories(home.resolve("textures"));
        for (var element : entries) {
            check(generation);
            JsonObject entry = element.getAsJsonObject();
            asset(manifest, home, entry, "file", "sha256", generation);
            if (entry.has("gif") && !entry.get("gif").isJsonNull()) {
                try { asset(manifest, home, entry, "gif", "gif_sha256", generation); }
                catch (Exception failedGif) {
                    check(generation);
                    WaveMotes.LOGGER.debug("[WaveChat] GIF unavailable, using PNG: {}", failedGif.toString());
                }
            }
        }
        check(generation);
        atomicWrite(home.resolve("manifest.json"), body.getBytes(StandardCharsets.UTF_8));
        atomicWrite(dynRoot().resolve("last.txt"), key.getBytes(StandardCharsets.UTF_8));
        prepare(body, key, generation);
    }

    private static JsonArray validate(JsonObject root) {
        JsonArray entries = root.getAsJsonArray("emotes");
        if (entries == null || entries.size() > 6400) throw new IllegalArgumentException("invalid emote count");
        java.util.Set<Integer> points = new java.util.HashSet<>();
        for (var element : entries) {
            JsonObject entry = element.getAsJsonObject();
            String text = entry.get("codepoint").getAsString();
            int cp = Integer.parseInt(text.startsWith("U+") ? text.substring(2) : text, 16);
            if (cp < 0xE000 || cp > 0xF8FF || !points.add(cp)
                    || !entry.get("name").getAsString().matches("[A-Za-z0-9_+-]{1,32}"))
                throw new IllegalArgumentException("invalid/duplicate emote glyph");
            filename(entry.get("file").getAsString());
            if (entry.has("gif") && !entry.get("gif").isJsonNull()) filename(entry.get("gif").getAsString());
        }
        return entries;
    }
    private static String filename(String file) {
        if (!file.matches("[A-Za-z0-9_][A-Za-z0-9_.-]{0,63}\\.(png|gif)") || file.contains(".."))
            throw new IllegalArgumentException("invalid emote filename");
        return file;
    }
    private static void asset(URI manifest, Path home, JsonObject entry, String field,
            String hashField, long generation) throws Exception {
        String file = filename(entry.get(field).getAsString());
        Path destination = home.resolve("textures").resolve(file);
        String expected = entry.has(hashField) ? entry.get(hashField).getAsString() : "";
        if (!expected.isEmpty() && !expected.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("invalid emote hash");
        if (Files.isRegularFile(destination)
                && (expected.isEmpty() || digest(Files.readAllBytes(destination)).equals(expected))) return;
        byte[] data = fetch(manifest.resolve(file), MAX_FILE);
        check(generation);
        if (!expected.isEmpty() && !digest(data).equals(expected)) throw new IllegalArgumentException("emote checksum mismatch");
        atomicWrite(destination, data);
    }

    private static void prepare(String body, String key, long generation) throws Exception {
        check(generation);
        JsonObject root = JsonParser.parseString(body).getAsJsonObject();
        JsonArray entries = validate(root);
        String version = digest(body.getBytes(StandardCharsets.UTF_8));
        if (key.equals(currentKey) && version.equals(installedVersion)) return;
        Map<Integer, LiveEmoteGlyphs.Slot> slots = new LinkedHashMap<>();
        Map<String, Integer> names = new LinkedHashMap<>();
        long bytes = 0;
        try {
            for (var element : entries) {
                check(generation);
                JsonObject entry = element.getAsJsonObject();
                int cp = Integer.parseInt(entry.get("codepoint").getAsString().replace("U+", ""), 16);
                Path textures = dynDirFor(key).resolve("textures");
                DecodedMedia still = decode(textures.resolve(filename(entry.get("file").getAsString())), 1);
                DecodedMedia moving = null;
                if (entry.has("gif") && !entry.get("gif").isJsonNull()) {
                    try { moving = decode(textures.resolve(filename(entry.get("gif").getAsString())), 60); }
                    catch (Exception missingGif) { /* still remains fully usable */ }
                }
                bytes += (long) still.atlas().getWidth() * still.atlas().getHeight() * 4;
                long reservedStills = (long)(entries.size() - slots.size() - 1) * 64 * 64 * 4;
                if (moving != null && bytes + reservedStills
                        + (long)moving.atlas().getWidth()*moving.atlas().getHeight()*4 > MAX_DECODED) {
                    moving.close(); moving = null; // a huge animated guild still has every PNG
                }
                if (moving != null) bytes += (long) moving.atlas().getWidth() * moving.atlas().getHeight() * 4;
                slots.put(cp, new LiveEmoteGlyphs.Slot(still, moving));
                if (bytes > MAX_DECODED) throw new IllegalArgumentException("emote set exceeds 128 MiB decoded budget");
                if ((!entry.has("active") || entry.get("active").getAsBoolean())
                        && (!entry.has("retired") || !entry.get("retired").getAsBoolean()))
                    names.putIfAbsent(entry.get("name").getAsString(), cp);
            }
            check(generation);
            Minecraft.getInstance().execute(() -> {
                if (generation != GENERATION.get()) { slots.values().forEach(LiveEmoteGlyphs.Slot::close); return; }
                long begin = System.nanoTime();
                LiveEmoteGlyphs.install(key, slots);
                EmoteCatalog.replaceCommunity(names);
                AnimatedEmotes.clear();
                currentKey = key; installedVersion = version;
                WaveMotes.LOGGER.info("[WaveChat] live emotes: {} glyphs, {} active names, apply {} ms, resource reloads=0",
                        slots.size(), names.size(), (System.nanoTime() - begin) / 1_000_000.0);
            });
        } catch (Exception error) {
            slots.values().forEach(LiveEmoteGlyphs.Slot::close);
            throw error;
        }
    }
    private static DecodedMedia decode(Path file, int frames) throws Exception {
        if (Files.size(file) > MAX_FILE) throw new IllegalArgumentException("cached emote too large");
        byte[] data = Files.readAllBytes(file);
        EmoteImageLimits.validate(data);
        return MediaDecoder.decode(data, 64, frames, frames == 1 ? .004096 : .24576);
    }
    private static byte[] fetch(URI uri, int maximum) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(20))
                .header("User-Agent", "WaveChat/" + WaveMotes.MOD_ID).GET().build();
        HttpResponse<InputStream> response = WaveHttp.sendFollowing(request, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream stream = response.body()) {
            if (response.statusCode() != 200) throw new IllegalStateException("emote HTTP " + response.statusCode());
            byte[] data = stream.readNBytes(maximum + 1);
            if (data.length > maximum) throw new IllegalArgumentException("emote response too large");
            return data;
        }
    }
    private static void atomicWrite(Path destination, byte[] data) throws Exception {
        Files.createDirectories(destination.getParent());
        Path temporary = Files.createTempFile(destination.getParent(), ".emote-", ".tmp");
        try {
            Files.write(temporary, data);
            Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally { Files.deleteIfExists(temporary); }
    }
}
