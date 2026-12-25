package xyz.w4ve.wavemotes.client.upload;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.WaveHttp;
import xyz.w4ve.wavemotes.client.WaveMotesConfig;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Sending an image from the game to chat (WaveChat F3).
 *
 * <p><b>How you prove who you are:</b> there is no token to copy and no password.
 * The mod invents a random {@code serverId} and "joins" the Mojang session
 * servers with it, exactly like joining any premium server. Then it hands the
 * backend that same {@code serverId} and its name; the backend asks Mojang
 * <i>who</i> joined with that id. If Mojang answers with the UUID, the account is
 * really yours: nobody can send that POST in your name without your session. The
 * {@code serverId} is used once and once only.
 *
 * <p>The image is NOT sent to chat from here: the backend publishes it and tells
 * the bot, which spreads it to every server and to Discord. That way the message
 * goes out once and down the same path as any other image.
 */
public final class UploadService {
	private UploadService() {}

	/** A public destination the bot checked against the Discord permissions. */
	public record DiscordChannel(String id, String name, String category) {
		public String label() {
			return (category == null || category.isBlank() ? "" : category + "  ›  ") + "#" + name;
		}
	}

	/** Visible Discord member, ready for the {@code @name} autocomplete. */
	public record DiscordMember(String id, String name, String display, String ign,
			String mention) {}

	/** One upload at a time: it avoids the slip of sending the same screenshot four times. */
	private static final AtomicBoolean BUSY = new AtomicBoolean();
	private static final AtomicBoolean EDITING = new AtomicBoolean();

	private static final SecureRandom RANDOM = new SecureRandom();

	/** What the backend accepts. Checked here so the upload is not spent for nothing. */
	private static final int MAX_BYTES = 16 * 1024 * 1024;

	public static boolean busy() {
		return BUSY.get();
	}

	/**
	 * Uploads an image and reports how it went in local chat. It does not block: all
	 * the work (session, network) runs on a separate thread.
	 *
	 * @param data     bytes of the file, as they are
	 * @param filename original name, only to work out the type
	 */
	public static void send(byte[] data, String filename) {
		send(data, filename, "");
	}

	/**
	 * Same, but with the text that goes with the image (the composer one). It goes in
	 * the SAME message as the image: travelling apart it would arrive out of order
	 * with respect to whatever everyone else writes.
	 *
	 * @param caption free text, may be empty
	 */
	public static void send(byte[] data, String filename, String caption) {
		send(data, filename, caption, null);
	}

	/** Same as {@link #send(byte[], String, String)}, with a notice on success. */
	public static void send(byte[] data, String filename, String caption, Runnable onSuccess) {
		send(data, filename, caption, "", onSuccess);
	}

	/** Publishes only in the chosen Discord channel, without relaying to Minecraft. */
	public static void sendToDiscord(byte[] data, String filename, String caption,
			DiscordChannel channel, Runnable onSuccess) {
		if (channel == null || channel.id() == null || !channel.id().matches("[0-9]{1,20}")) {
			feedback("wavechat.discord.channel_invalid");
			return;
		}
		send(data, filename, caption, channel.id(), onSuccess);
	}

	private static void send(byte[] data, String filename, String caption,
			String discordChannel, Runnable onSuccess) {
		WaveMotesConfig cfg = WaveMotesConfig.get();
		if (!cfg.uploadEnabled) {
			feedback("wavechat.upload.disabled");
			return;
		}
		if (data == null || data.length == 0) {
			feedback("wavechat.upload.empty");
			return;
		}
		if (data.length > MAX_BYTES) {
			feedback("wavechat.upload.too_big", data.length / 1024 / 1024, MAX_BYTES / 1024 / 1024);
			return;
		}
		// A server that said it does not take uploads is told to the player in
		// words, here, rather than found out as a network error thirty seconds
		// later. A server that said nothing is left alone: everything worked
		// before /hello existed and has to keep working.
		if (!xyz.w4ve.wavemotes.client.hub.Hubs.can(
				xyz.w4ve.wavemotes.client.hub.Hub.UPLOAD)) {
			feedback("wavechat.hub.cannot_upload");
			return;
		}
		if (!BUSY.compareAndSet(false, true)) {
			feedback("wavechat.upload.busy");
			return;
		}
		feedback("wavechat.upload.sending");
		Thread t = new Thread(() -> {
			try {
				upload(data, filename, caption == null ? "" : caption,
						discordChannel == null ? "" : discordChannel,
						xyz.w4ve.wavemotes.client.hub.Hubs.upload());
				if (onSuccess != null) {
					onSuccess.run();
				}
			} catch (Exception e) {
				WaveMotes.LOGGER.warn("[WaveChat] upload failed: {}", e.toString());
				feedback("wavechat.upload.failed", e.getMessage() != null ? e.getMessage() : e.toString());
			} finally {
				BUSY.set(false);
			}
		}, "WaveChat-Upload");
		t.setDaemon(true);
		t.start();
	}

	/** Downloads the list the bot already filtered by permissions; never blocks the render. */
	public static CompletableFuture<List<DiscordChannel>> discordChannels() {
		return discordList("channels").thenApply(UploadService::parseDiscordChannels);
	}

	/**
	 * Downloads the members the bot allows mentioning. It uses the same session
	 * proof as the uploads: the Discord member list is neither exposed in a public
	 * GET nor stored inside the jar.
	 */
	public static CompletableFuture<List<DiscordMember>> discordMembers() {
		return discordList("members").thenApply(UploadService::parseDiscordMembers);
	}

	/** Edits the Discord webhook matching the most recent message of our own. */
	public static void editDiscordMessage(String original, String replacement) {
		String before = original == null ? "" : original.strip();
		String after = replacement == null ? "" : replacement.strip();
		if (before.isEmpty() || after.isEmpty() || before.equals(after)) {
			feedback("wavechat.edit.no_change");
			return;
		}
		if (!EDITING.compareAndSet(false, true)) {
			feedback("wavechat.edit.busy");
			return;
		}
		CompletableFuture.runAsync(() -> {
			try {
				String form = Proof.obtain().asForm()
						+ "&action=edit&original=" + formValue(before)
						+ "&replacement=" + formValue(after);
				HttpRequest request = HttpRequest.newBuilder(
						URI.create(xyz.w4ve.wavemotes.client.hub.Hubs.upload()))
						.header("Content-Type", "application/x-www-form-urlencoded")
						.header("User-Agent", "WaveChat/" + WaveMotes.MOD_ID)
						.timeout(Duration.ofSeconds(30))
						.POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
						.build();
				HttpResponse<String> response = WaveHttp.send(
						request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
				if (response.statusCode() != 200 && response.statusCode() != 204) {
					String detail = response.body() == null ? "" : response.body().strip();
					throw new IllegalStateException("HTTP " + response.statusCode() + " " + detail);
				}
			} catch (Exception e) {
				WaveMotes.LOGGER.warn("[WaveChat] editing the message failed: {}", e.toString());
				feedback("wavechat.edit.failed", e.getMessage() == null ? e.toString() : e.getMessage());
			} finally {
				EDITING.set(false);
			}
		});
	}

	private static CompletableFuture<String> discordList(String action) {
        String endpoint = xyz.w4ve.wavemotes.client.hub.Hubs.upload();
        var client = Minecraft.getInstance();
        Object connection = client.getConnection();
        var account = client.getUser().getProfileId();
		return CompletableFuture.supplyAsync(() -> {
			try {
                if (endpoint.isBlank() || connection == null || connection != client.getConnection()
                        || !account.equals(client.getUser().getProfileId())) throw new IllegalStateException("community changed");
				String form = Proof.obtain().asForm()
						+ "&action=" + formValue(action);
                if (connection != client.getConnection() || !account.equals(client.getUser().getProfileId())
                        || !endpoint.equals(xyz.w4ve.wavemotes.client.hub.Hubs.upload())) throw new IllegalStateException("community changed");
				HttpRequest request = HttpRequest.newBuilder(
						URI.create(endpoint))
						.header("Accept", "application/json")
						.header("Content-Type", "application/x-www-form-urlencoded")
						.header("User-Agent", "WaveChat/" + WaveMotes.MOD_ID)
						.timeout(Duration.ofSeconds(30))
						.POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
						.build();
				HttpResponse<String> response = WaveHttp.send(
						request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
					if (response.statusCode() != 200) {
						throw new IllegalStateException("HTTP " + response.statusCode());
					}
                if (connection != client.getConnection() || !account.equals(client.getUser().getProfileId())
                        || !endpoint.equals(xyz.w4ve.wavemotes.client.hub.Hubs.upload())) throw new IllegalStateException("community changed");
					return response.body();
			} catch (Exception e) {
				throw new CompletionException(e);
			}
		});
	}

	// ---------------------------------------------------------------- server album

	/** One photo of the server album (backend/album_store.py). */
	public record AlbumPhoto(long id, String file, String thumb, int width, int height, String by,
			String caption, long created, boolean canDelete) {}

	/** A page of the album, newest first. {@code base} is where the files are served from. */
	public record AlbumPage(String base, List<AlbumPhoto> photos, boolean more) {}

	private static final AtomicBoolean ALBUM_BUSY = new AtomicBoolean();

	/** Photos older than {@code before} (0 = the newest ones). Never blocks the render. */
	public static CompletableFuture<AlbumPage> albumList(long before) {
		return albumForm("album_list", "&before=" + Math.max(0, before)).thenApply(UploadService::parseAlbumPage);
	}

	/** Deletes a photo of yours (or any, for the album's admins). */
	public static CompletableFuture<String> albumDelete(long id) {
		return albumForm("album_delete", "&photoId=" + id).thenApply(body -> {
			JsonElement status = JsonParser.parseString(body).getAsJsonObject().get("status");
			return status == null ? "" : status.getAsString();
		});
	}

	/**
	 * Uploads a screenshot to the server album, with a line in chat when it is there (or why not).
	 * One at a time, like images to chat.
	 */
	public static void albumAdd(java.nio.file.Path path, Runnable onSuccess) {
		if (!WaveMotesConfig.get().uploadEnabled) {
			feedback("wavechat.upload.disabled");
			return;
		}
		if (!ALBUM_BUSY.compareAndSet(false, true)) {
			feedback("wavechat.album.busy");
			return;
		}
		String endpoint = xyz.w4ve.wavemotes.client.hub.Hubs.upload();
		feedback("wavechat.album.sending");
		CompletableFuture.runAsync(() -> {
			try {
				byte[] data = java.nio.file.Files.readAllBytes(path);
				if (data.length > MAX_BYTES) {
					feedback("wavechat.upload.too_big", data.length / 1024 / 1024, MAX_BYTES / 1024 / 1024);
					return;
				}
				Proof proof = Proof.obtain();
				String boundary = "wc" + Long.toHexString(RANDOM.nextLong());
				ByteArrayOutputStream out = new ByteArrayOutputStream(data.length + 512);
				proof.writeTo(out, boundary);
				out.write(field(boundary, "action", "album_add"));
				out.write(field(boundary, "caption", ""));
				String head = "--" + boundary + "\r\n"
						+ "Content-Disposition: form-data; name=\"file\"; filename=\""
						+ safeName(path.getFileName().toString()) + "\"\r\n"
						+ "Content-Type: application/octet-stream\r\n\r\n";
				out.write(head.getBytes(StandardCharsets.UTF_8));
				out.write(data);
				out.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
				HttpRequest req = HttpRequest.newBuilder(URI.create(endpoint))
						.header("Content-Type", "multipart/form-data; boundary=" + boundary)
						.header("Accept", "application/json")
						.header("User-Agent", "WaveChat/" + WaveMotes.MOD_ID)
						.timeout(Duration.ofSeconds(60))
						.POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray()))
						.build();
				HttpResponse<String> res = WaveHttp.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
				if (res.statusCode() != 200) {
					throw new IllegalStateException(albumError(res));
				}
				boolean added = JsonParser.parseString(res.body()).getAsJsonObject().get("new").getAsBoolean();
				feedback(added ? "wavechat.album.added" : "wavechat.album.already");
				if (onSuccess != null) {
					onSuccess.run();
				}
			} catch (Exception e) {
				WaveMotes.LOGGER.warn("[WaveChat] album upload failed: {}", e.toString());
				feedback("wavechat.album.failed", e.getMessage() == null ? e.toString() : e.getMessage());
			} finally {
				ALBUM_BUSY.set(false);
			}
		});
	}

	/** A backend from before the album answers album_* as an upload with no file: say it in words. */
	private static String albumError(HttpResponse<String> res) {
		String detail = res.body() == null ? "" : res.body().strip();
		if (res.statusCode() == 400 && (detail.contains("the file is missing") || detail.contains("falta el archivo")) || res.statusCode() == 404) {
			return net.minecraft.network.chat.Component.translatable("wavechat.album.unsupported").getString();
		}
		return "HTTP " + res.statusCode() + (detail.isEmpty() ? "" : " " + detail.substring(0, Math.min(120, detail.length())));
	}

	private static CompletableFuture<String> albumForm(String action, String extra) {
		String endpoint = xyz.w4ve.wavemotes.client.hub.Hubs.upload();
		return CompletableFuture.supplyAsync(() -> {
			try {
				if (endpoint.isBlank()) {
					throw new IllegalStateException(net.minecraft.network.chat.Component
							.translatable("wavechat.album.unsupported").getString());
				}
				String form = Proof.obtain().asForm() + "&action=" + formValue(action) + extra;
				HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint))
						.header("Accept", "application/json")
						.header("Content-Type", "application/x-www-form-urlencoded")
						.header("User-Agent", "WaveChat/" + WaveMotes.MOD_ID)
						.timeout(Duration.ofSeconds(30))
						.POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
						.build();
				HttpResponse<String> response = WaveHttp.send(
						request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
				if (response.statusCode() != 200) {
					throw new IllegalStateException(albumError(response));
				}
				return response.body();
			} catch (Exception e) {
				throw new CompletionException(e);
			}
		});
	}

	/** The backend's page, dropping entries whose file names could not be fetched safely. */
	static AlbumPage parseAlbumPage(String json) {
		JsonObject root = JsonParser.parseString(json).getAsJsonObject();
		String base = string(root, "base");
		List<AlbumPhoto> photos = new ArrayList<>();
		JsonElement list = root.get("photos");
		if (list != null && list.isJsonArray()) {
			for (JsonElement element : list.getAsJsonArray()) {
				JsonObject o = element.getAsJsonObject();
				String file = string(o, "file");
				String thumb = string(o, "thumb");
				if (!file.matches("[a-zA-Z0-9][a-zA-Z0-9_.-]{0,63}") || !thumb.matches("[a-zA-Z0-9][a-zA-Z0-9_.-]{0,63}")) {
					continue;
				}
				photos.add(new AlbumPhoto(o.get("id").getAsLong(), file, thumb,
						o.has("width") ? o.get("width").getAsInt() : 0, o.has("height") ? o.get("height").getAsInt() : 0,
						string(o, "by"), string(o, "caption"), o.has("created") ? o.get("created").getAsLong() : 0L,
						o.has("canDelete") && o.get("canDelete").getAsBoolean()));
			}
		}
		boolean https = base.startsWith("https://") || base.startsWith("http://127.0.0.1");
		return new AlbumPage(https ? base : "", List.copyOf(photos),
				root.has("more") && root.get("more").getAsBoolean());
	}

	private static String formValue(String value) {
		return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
	}

	/** Converts the backend answer and drops incomplete entries. */
	static List<DiscordChannel> parseDiscordChannels(String json) {
		JsonObject root = JsonParser.parseString(json).getAsJsonObject();
		List<DiscordChannel> channels = new ArrayList<>();
		for (JsonElement element : root.getAsJsonArray("channels")) {
			JsonObject item = element.getAsJsonObject();
			String id = string(item, "id");
			String name = string(item, "name");
			String category = string(item, "category");
			if (id.matches("[0-9]{1,20}") && !name.isBlank()) {
				channels.add(new DiscordChannel(id, name, category));
			}
		}
		return List.copyOf(channels);
	}

	/** Converts the answer and drops IDs/names that are no good as a mention. */
	static List<DiscordMember> parseDiscordMembers(String json) {
		JsonObject root = JsonParser.parseString(json).getAsJsonObject();
		List<DiscordMember> members = new ArrayList<>();
		JsonElement list = root.get("members");
		if (list == null || !list.isJsonArray()) {
			return List.of();
		}
		for (JsonElement element : list.getAsJsonArray()) {
			JsonObject item = element.getAsJsonObject();
			String id = string(item, "id");
			String name = string(item, "name").strip();
			String display = string(item, "display").strip();
			String ign = string(item, "ign").strip();
			String mention = string(item, "mention").strip();
			if (id.matches("[0-9]{1,20}") && !name.isBlank()) {
				if (!mention.matches("[A-Za-z0-9_.]{1,32}")) {
					mention = name;
				}
				members.add(new DiscordMember(id, name, display, ign, mention));
			}
		}
		return List.copyOf(members);
	}

	private static String string(JsonObject object, String key) {
		JsonElement value = object.get(key);
		return value == null || value.isJsonNull() ? "" : value.getAsString();
	}

	private static void upload(byte[] data, String filename, String caption,
			String discordChannel, String url) throws Exception {
		Proof proof = Proof.obtain();
		String boundary = "wc" + Long.toHexString(RANDOM.nextLong());
		byte[] body = multipart(boundary, proof, safeName(filename),
				caption, discordChannel, data);

		HttpRequest req = HttpRequest.newBuilder(URI.create(url))
				.header("Content-Type", "multipart/form-data; boundary=" + boundary)
				.header("User-Agent", "WaveChat/" + WaveMotes.MOD_ID)
				.timeout(Duration.ofSeconds(60))
				.POST(HttpRequest.BodyPublishers.ofByteArray(body))
				.build();
		HttpResponse<String> res = WaveHttp.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		if (res.statusCode() == 200) {
			// No success message: the image shows up in chat a second later and
			// announcing something you can already see just burns lines. Failures are said.
			return;
		}
		// The backend answers in short plain text: it can be shown as it is.
		String detail = res.body() == null ? "" : res.body().trim();
		if (detail.length() > 120) {
			detail = detail.substring(0, 120);
		}
		feedback("wavechat.upload.rejected", res.statusCode(), detail);
	}

	/** The name only, no paths, and with a known extension. */
	private static String safeName(String filename) {
		String name = filename == null ? "" : filename;
		int cut = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
		name = cut >= 0 ? name.substring(cut + 1) : name;
		name = name.replaceAll("[^A-Za-z0-9_.-]", "_");
		if (name.isEmpty()) {
			name = "image.png";
		}
		String lower = name.toLowerCase(Locale.ROOT);
		// The same list as ImageSources: one single source, or they drift apart and
		// you end up rejecting here what you accepted there.
		if (ImageSources.EXTS.stream().noneMatch(lower::endsWith)) {
			name = name + ".png";
		}
		return name;
	}

	private static byte[] multipart(String boundary, Proof proof,
			String filename, String caption, String discordChannel, byte[] data) throws Exception {
		ByteArrayOutputStream out = new ByteArrayOutputStream(data.length + 512);
		proof.writeTo(out, boundary);
		out.write(field(boundary, "caption", caption));
		out.write(field(boundary, "discordChannel", discordChannel));
		String head = "--" + boundary + "\r\n"
				+ "Content-Disposition: form-data; name=\"file\"; filename=\"" + filename + "\"\r\n"
				+ "Content-Type: application/octet-stream\r\n\r\n";
		out.write(head.getBytes(StandardCharsets.UTF_8));
		out.write(data);
		out.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
		return out.toByteArray();
	}

	/** Package private: {@link Proof} writes its own fields into the same body. */
	static byte[] field(String boundary, String name, String value) {
		String s = "--" + boundary + "\r\n"
				+ "Content-Disposition: form-data; name=\"" + name + "\"\r\n\r\n"
				+ value + "\r\n";
		return s.getBytes(StandardCharsets.UTF_8);
	}

	/** Message in your own chat (it travels nowhere). */
	private static void feedback(String key, Object... args) {
		Minecraft mc = Minecraft.getInstance();
		mc.execute(() -> {
			if (mc.gui != null) {
				mc.gui.getChat().addMessage(Component.translatable(key, args));
			}
		});
	}
}
