package xyz.w4ve.wavemotes.server;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import xyz.w4ve.wavemotes.WaveMotes;

/**
 * The server half's settings: one small file, with the reasons written in it.
 *
 * <p>Written the way MCDR writes its configs and not the way a mod usually
 * does: every option has a comment above it saying what it is for, in the
 * file itself, because the person who opens this at three in the morning is
 * not going to go and find a web page first.
 *
 * <p>It is written on first run and never rewritten, so a comment somebody
 * added stays. An option that arrives in a later version is simply absent, and
 * absent means the default.
 */
public final class ServerConfig {

	private static final String FILE = "wavechat-server.json";

	/** Written out the first time, comments and all. JSON5-ish: read leniently. */
	private static final String TEMPLATE = """
			{
			  // WaveChat, the server side. This file is yours: the mod writes it
			  // once and never touches it again, so anything you add stays.
			  //
			  // Nothing here is required. With the file as it comes, the mod does
			  // one thing: it tells the clients that have WaveChat where this
			  // server's WaveChat lives, so they do not have to be told by hand.

			  // Where this server's WaveChat answers. This is the one that matters.
			  // A client that hears it stops needing a DNS record or a command:
			  // it just works when they join.
			  // Leave it empty and nothing is announced.
			  "hub": "",

			  // Require Minecraft/Discord account linking before playing. Unlinked
			  // players receive a code to enter with /link in your Discord.
			  "require_link": false,
			  // Optional invite URL shown in the disconnect message.
			  "link_discord_url": "",

			  // With a W4VE pairing (config/wavechat/w4ve-identity.json, written by
			  // `w4ve configure` or `w4ve join`), this server shows the
			  // community's chat and sends its own to it. Nothing to set here.
			  // To stop either, uncomment the line:
			  //   "native_relay": false,             // stop showing the community's chat
			  //   "native_capture_channel": "",      // stop sending this server's chat

			  // Turn ':shortcode:' into the emote for EVERYBODY, including players
			  // with no mod at all, by rewriting the message as it passes through
			  // the server. Needs the emote font to reach them somehow, which
			  // normally means a resource pack.
			  // Off by default: without that font they would see an empty square.
			  // The list is yours: put it in server-emotes.json next to this file
			  // (the hub's emotes manifest.json works as it is).
			  "expand_shortcodes": false,

			  // How many emotes one message may carry. A message made of two
			  // hundred emotes is not a message, it is a way to make everybody
			  // else's chat unreadable.
			  "max_emotes_per_message": 8,

			  // A reply travels as ordinary text ("↪ Someone: what they said |
			  // my reply"), which is what lets people without the mod read it.
			  // It also means anybody can type one by hand and make it look
			  // like somebody said something they never said.
			  // With this on, a quote nobody can find in the recent chat keeps
			  // its words but loses the arrow, so it reads as a claim instead
			  // of as a quotation. Nothing is ever deleted.
			  "check_replies": false
			}
			""";

	private String hub = "";
	private boolean requireLink = false;
	private String linkDiscordUrl = "";
	public boolean requireLink(){return requireLink;}
	public String linkDiscordUrl(){return linkDiscordUrl;}
	private boolean expandShortcodes = false;
	private int maxEmotes = 8;
	private boolean checkReplies = false;
	private Boolean nativeRelay = null;
	/** Unset means yes when paired: a pairing is the operator saying so. */
	public boolean nativeRelay(boolean paired) { return nativeRelay != null ? nativeRelay : paired; }
	private String nativeCaptureChannel = null;
	/** The shared channel this server publishes its chat to; unset follows the pairing. */
	public String nativeCaptureChannel(String paired) { return nativeCaptureChannel != null ? nativeCaptureChannel : paired; }

	public String hub() {
		return hub;
	}

	/**
	 * Why W4VE did not turn community chat on, in its own words ("[CODE] ...").
	 * W4VE writes it when it refuses to pair (an http address, 20-dic) and
	 * empties it once paired: without it the mod has no hub to ask, and the
	 * admin saw a plain chat with no reason at all.
	 */
	private String w4veProblem = "";
	public String w4veProblem() {
		return w4veProblem;
	}

	public boolean expandShortcodes() {
		return expandShortcodes;
	}

	public int maxEmotes() {
		return maxEmotes;
	}

	public boolean checkReplies() {
		return checkReplies;
	}

	/** Read it, writing the commented default first if it is not there yet. */
	public static ServerConfig load(Path configDir) {
		ServerConfig out = new ServerConfig();
		Path path = configDir.resolve(FILE);
		try {
			if (!Files.isRegularFile(path)) {
				Files.createDirectories(configDir);
				Files.writeString(path, TEMPLATE, StandardCharsets.UTF_8);
				WaveMotes.LOGGER.info("[WaveChat] wrote {}, have a look at it", path);
				return out;
			}
			JsonObject root = JsonParser.parseString(strip(Files.readString(path,
					StandardCharsets.UTF_8))).getAsJsonObject();
			if(root.has("require_link")){
				out.requireLink=true; // an invalid explicit gate never silently admits players
				var required=root.get("require_link");
				if(!required.isJsonPrimitive()||!required.getAsJsonPrimitive().isBoolean())throw new IllegalArgumentException("require_link must be boolean");
				out.requireLink=required.getAsBoolean();
			}
			if(root.has("link_discord_url"))out.linkDiscordUrl=root.get("link_discord_url").getAsString().trim();
			if (root.has("hub")) {
				out.hub = root.get("hub").getAsString().trim();
			}
			if (root.has("w4ve_problem") && root.get("w4ve_problem").isJsonPrimitive()) {
				out.w4veProblem = root.get("w4ve_problem").getAsString().trim();
			}
			if (root.has("expand_shortcodes")) {
				out.expandShortcodes = root.get("expand_shortcodes").getAsBoolean();
			}
			if (root.has("max_emotes_per_message")) {
				out.maxEmotes = Math.max(0, root.get("max_emotes_per_message").getAsInt());
			}
			if (root.has("check_replies")) {
				out.checkReplies = root.get("check_replies").getAsBoolean();
			}
			if (root.has("native_relay")) {
				var enabled = root.get("native_relay");
				if (!enabled.isJsonPrimitive() || !enabled.getAsJsonPrimitive().isBoolean())
					throw new IllegalArgumentException("native_relay must be a boolean");
				out.nativeRelay = enabled.getAsBoolean();
			}
			if (root.has("native_capture_channel")) {
				String channel = root.get("native_capture_channel").getAsString().trim();
				if (!channel.isEmpty() && !channel.matches("[A-Za-z0-9_.:-]{1,128}"))
					throw new IllegalArgumentException("native_capture_channel is not a channel id");
				out.nativeCaptureChannel = channel;
			}
		} catch (IOException | RuntimeException bad) {
			// A config somebody broke is not a reason to refuse to start a
			// server. Say which file and what, and carry on with the defaults.
			WaveMotes.LOGGER.warn("[WaveChat] could not read {}: {}. Using the "
					+ "defaults; fix the file and restart.", path, bad.toString());
		}
		return out;
	}

	/**
	 * Take the {@code //} comments out before parsing.
	 *
	 * <p>Comments are the whole point of the file, and JSON does not have them.
	 * Rather than reach for a YAML library (a dependency, in a mod that has
	 * none), they are removed here. Anything inside a string is left alone, so
	 * a URL keeps its {@code //}.
	 */
	public static String strip(String text) {
		StringBuilder out = new StringBuilder(text.length());
		boolean inString = false;
		boolean escaped = false;
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (inString) {
				out.append(c);
				if (escaped) {
					escaped = false;
				} else if (c == '\\') {
					escaped = true;
				} else if (c == '"') {
					inString = false;
				}
				continue;
			}
			if (c == '"') {
				inString = true;
				out.append(c);
				continue;
			}
			if (c == '/' && i + 1 < text.length() && text.charAt(i + 1) == '/') {
				while (i < text.length() && text.charAt(i) != '\n') {
					i++;
				}
				out.append('\n');
				continue;
			}
			out.append(c);
		}
		return out.toString();
	}
}
