package xyz.w4ve.wavemotes.client;

import com.mojang.blaze3d.platform.InputConstants;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import org.lwjgl.glfw.GLFW;

import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.media.MediaStore;
import xyz.w4ve.wavemotes.client.WaveOops;
import xyz.w4ve.wavemotes.client.music.JamInvite;
import xyz.w4ve.wavemotes.client.music.MusicFiles;
import xyz.w4ve.wavemotes.client.music.MusicService;
import xyz.w4ve.wavemotes.client.music.Track;
import xyz.w4ve.wavemotes.client.music.MusicHud;
import xyz.w4ve.wavemotes.client.music.MusicPlayer;
import xyz.w4ve.wavemotes.client.music.MusicScreen;
import xyz.w4ve.wavemotes.client.music.OggDuration;
import xyz.w4ve.wavemotes.client.music.Track;
import xyz.w4ve.wavemotes.client.media.ChatImageControls;
import xyz.w4ve.wavemotes.client.dm.DirectMessages;
import xyz.w4ve.wavemotes.client.dm.DirectMessagesScreen;
import xyz.w4ve.wavemotes.client.reply.NotificationSound;
import xyz.w4ve.wavemotes.client.upload.ImageSources;
import xyz.w4ve.wavemotes.client.upload.DropTarget;
import xyz.w4ve.wavemotes.client.upload.ScreenshotPicker;
import xyz.w4ve.wavemotes.client.upload.ScreenshotShelf;
import xyz.w4ve.wavemotes.client.update.VersionCheck;

/**
 * Client entry point:
 *  - loads config + catalog (own embedded emotes + Discord emojis),
 *  - registers the key that opens the settings (unbound by default),
 *  - registers the {@code /wc} and {@code /wavechat} commands so the settings
 *    screen can be opened without depending on Mod Menu.
 * Autocomplete lives in the {@code CommandSuggestionsMixin} mixin.
 */
public class WaveMotesClient implements ClientModInitializer {
	private static KeyMapping openConfigKey;
	private static KeyMapping openShotsKey;

	@Override
	public void onInitializeClient() {
		WaveMotesConfig.load();
		EmoteCatalog.load();
		EmoteSync.init();
		DiscordMentions.init();
		DirectMessages.init();
		ScreenshotShelf.init();
		// Leaving a world does not stop the music, so there has to be a way to
		// reach it from out here: the record in the corner is only drawn in game.
		xyz.w4ve.wavemotes.client.music.MenuMusicButton.register();
        VersionCheck.registerButton();
		// A server with the same jar can tell us where its WaveChat is, which
		// is the one way of finding it that asks nothing of the player and
		// nothing of DNS.
		xyz.w4ve.wavemotes.client.hub.HubListener.register();
		xyz.w4ve.wavemotes.client.hub.ServerVouch.register();
		// La cola sobrevive a cerrar el juego: perder un album porque se
		// reinicio el cliente es justo lo que molesta de un reproductor.
		xyz.w4ve.wavemotes.client.music.MusicQueue.restore();
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
				.CLIENT_STOPPING.register(client ->
						xyz.w4ve.wavemotes.client.music.MusicQueue.persist());
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
			// Scope first: EmoteSync asks it before deciding to download anything.
			WaveChatScope.onJoin();
			ScopeHint.onJoin();
			// Then ask this server where its WaveChat is. Off the render thread
			// and never blocking: what it finds is used by whatever asks next,
			// and what it does not find leaves the old addresses in charge.
			xyz.w4ve.wavemotes.client.hub.Hubs.onJoin();
			EmoteSync.onJoin();
			VersionCheck.onJoin();
            xyz.w4ve.wavemotes.client.update.PatchNotes.onJoin();
		});

		openConfigKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.wavechat.config",
				InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_UNKNOWN, // sin tecla por defecto; el usuario la asigna en Controles
				"key.categories.wavechat"
		));

		HudRenderCallback.EVENT.register((graphics, delta) -> MusicHud.render(graphics));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			for (Runnable next; (next = NEXT_TICK.poll()) != null; ) next.run();
			xyz.w4ve.wavemotes.client.chat.ChatSync.tick(client);
            xyz.w4ve.wavemotes.client.update.PatchNotes.tick(client);
            VersionCheck.tick(client);
			// On the first tick and not in this entrypoint: client entrypoints run
			// from the Minecraft constructor, before the window exists, and the drop
			// callback needs its handle. install() protects itself from repeats.
			DropTarget.install();
			DirectMessages.tick(client);
			// The music does not go through Minecraft's mixer, so it has to follow the
			// master slider by hand: otherwise muting the game leaves it playing.
			MusicPlayer.tick();
			// Who else is on the same track. Nearly every call returns immediately:
			// it only speaks up every fifteen seconds, or when the track changes.
			xyz.w4ve.wavemotes.client.music.JamPresence.tick();
			// Gets what is queued onto the disk before its turn, so a queue does
			// not go quiet for ten seconds between two songs.
			xyz.w4ve.wavemotes.client.music.MusicPrefetch.tick();
			while (openConfigKey.consumeClick()) {
				client.setScreen(new ConfigScreen(client.screen));
			}
		});

		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
            xyz.w4ve.wavemotes.client.dm.WhisperCommands.register(dispatcher);
			dispatcher.register(ClientCommandManager.literal("wc")
					.executes(ctx -> openConfig())
					.then(ClientCommandManager.literal("chat")
                        .then(ClientCommandManager.literal("jump").then(ClientCommandManager.argument("id",StringArgumentType.word()).executes(ctx->{
                            xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.jump(StringArgumentType.getString(ctx,"id"));return 1;
                        })))
						.then(ClientCommandManager.literal("vanilla").executes(ctx -> {
							WaveMotesConfig.get().ownChatEnabled=false;WaveMotesConfig.get().save();
							((xyz.w4ve.wavemotes.client.mixin.ChatComponentAccessor) Minecraft.getInstance().gui.getChat())
									.wavemotes$refreshTrimmedMessages();return 1;
						}))
						.then(ClientCommandManager.literal("wavechat").executes(ctx -> {
							WaveMotesConfig.get().ownChatEnabled=true;WaveMotesConfig.get().save();
							xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.invalidate();return 1;
						})))
					.then(ClientCommandManager.literal("notes").executes(ctx -> {
                        nextTick(xyz.w4ve.wavemotes.client.update.PatchNotes::show);return 1;
                    }))
                    .then(ClientCommandManager.literal("dm")
							.executes(ctx -> openDms(null))
							.then(ClientCommandManager.argument("player", StringArgumentType.word())
									.executes(ctx -> openDms(
											StringArgumentType.getString(ctx, "player")))))
					// Local music test: no server involved yet. It takes an ogg from this
					// machine and, if there is an image sitting next to it with the same
					// name, uses it as the cover.
					.then(ClientCommandManager.literal("music")
							// On its own it opens the screen: typing "/wc music" and being
							// told the command is incomplete is a dead end.
							.executes(ctx -> {
								nextTick(() -> Minecraft.getInstance()
										.setScreen(new MusicScreen(null)));
								return 1;
							})
							.then(ClientCommandManager.literal("play")
									.then(ClientCommandManager.argument("file",
											StringArgumentType.greedyString())
											.executes(ctx -> playLocal(ctx.getSource(),
													StringArgumentType.getString(ctx, "file")))))
							.then(ClientCommandManager.literal("stop").executes(ctx -> {
								MusicPlayer.stopByUser();
								return 1;
							}))
							// Invite: the message carries the track and the instant it
							// started, which IS the session. Nothing is kept anywhere.
							.then(ClientCommandManager.literal("invite").executes(ctx -> invite(ctx.getSource())))
							// Kept deliberately out of the way: the numbers are worth
							// KEEPING (the yearly wrapped of the server is going to want
							// them) far more than they are worth a screen.
							.then(ClientCommandManager.literal("stats")
									.executes(ctx -> musicStats(ctx.getSource())))
							// The last thing that broke, for when the chat has
							// scrolled away and somebody is being asked "what did
							// it say exactly?".
							.then(ClientCommandManager.literal("oops").executes(ctx -> {
								String last = WaveOops.last();
								if (last.isEmpty()) {
									ctx.getSource().sendFeedback(Component.translatable(
											"wavechat.oops.none"));
									return 0;
								}
								Minecraft.getInstance().keyboardHandler.setClipboard(last);
								ctx.getSource().sendFeedback(Component.literal(last));
								ctx.getSource().sendFeedback(Component.translatable(
										"wavechat.oops.copied"));
								return 1;
							}))
							.then(ClientCommandManager.literal("join")
									.then(ClientCommandManager.argument("id", StringArgumentType.word())
											.then(ClientCommandManager.argument("start",
													LongArgumentType.longArg(0))
													.executes(ctx -> joinJam(ctx.getSource(),
															StringArgumentType.getString(ctx, "id"),
															LongArgumentType.getLong(ctx, "start"))))))
							.then(ClientCommandManager.literal("fwd").executes(ctx -> {
								MusicPlayer.nudge(MusicPlayer.NUDGE_SECONDS);
								return 1;
							}))
							.then(ClientCommandManager.literal("back").executes(ctx -> {
								MusicPlayer.nudge(-MusicPlayer.NUDGE_SECONDS);
								return 1;
							}))
							.then(ClientCommandManager.literal("seek")
									.then(ClientCommandManager.argument("seconds",
											IntegerArgumentType.integer(0))
											.executes(ctx -> {
												MusicPlayer.seekTo(IntegerArgumentType.getInteger(
														ctx, "seconds"));
												return 1;
											})))
							.then(ClientCommandManager.literal("vol")
									.then(ClientCommandManager.argument("percent",
											IntegerArgumentType.integer(0, 100))
											.executes(ctx -> {
												MusicPlayer.setVolume(IntegerArgumentType.getInteger(
														ctx, "percent") / 100.0F);
												return 1;
											}))))
					.then(ClientCommandManager.literal("sync").executes(ctx -> {
						EmoteSync.syncNow();
						return 1;
					}))
					// Turns the mod on for the server you are on. It exists as a command and
					// not only as a button because it is what the hint link fires: a
					// ClickEvent only knows how to run commands, and this one is client-side,
					// so nothing is sent to the server.
					.then(ClientCommandManager.literal("here").executes(ctx -> {
						String host = WaveChatScope.currentHost();
						if (host == null) {
							ctx.getSource().sendFeedback(Component.translatable(
									"wavechat.servers.not_connected"));
							return 0;
						}
						WaveMotesConfig cfg = WaveMotesConfig.get();
						cfg.enabledServers.add(host);
						cfg.save();
						xyz.w4ve.wavemotes.client.hub.Hubs.servicesChanged();
						ctx.getSource().sendFeedback(Component.translatable(
								"wavechat.scope.enabled_here", host));
						return 1;
					}))
					// Says where this server's WaveChat lives, for whoever cannot use
					// DNS for it: a bare IP, or a name somebody else controls. It is
					// asked straight away, so a wrong address is found out now and not
					// the next time somebody tries to send a picture.
					.then(ClientCommandManager.literal("hub")
							.then(ClientCommandManager.argument("url",
									com.mojang.brigadier.arguments.StringArgumentType.greedyString())
								.executes(ctx -> {
									String url = com.mojang.brigadier.arguments.StringArgumentType
											.getString(ctx, "url");
									boolean ok = xyz.w4ve.wavemotes.client.hub.Hubs.remember(url);
									ctx.getSource().sendFeedback(Component.translatable(
											ok ? "wavechat.hub.saved" : "wavechat.hub.no_answer",
											url));
									return ok ? 1 : 0;
								}))
							.executes(ctx -> {
								xyz.w4ve.wavemotes.client.hub.Hub hub =
										xyz.w4ve.wavemotes.client.hub.Hubs.current();
								ctx.getSource().sendFeedback(hub == null
										? Component.translatable("wavechat.hub.none")
										: Component.translatable("wavechat.hub.here",
												hub.base(),
												String.join(", ", hub.capabilities())));
								return 1;
							}))
					.then(ClientCommandManager.literal("update").executes(ctx -> {
						// Fired by the hint link, and also by whoever types it without having
						// seen any hint: it looks at what is published, and if there is something
						// new it downloads the jar into mods/ and disables the old one. Applied on restart.
						VersionCheck.run();
						return 1;
					}))
					.then(ClientCommandManager.literal("soundtest").executes(ctx -> {
						NotificationSound.playTest(false);
						ctx.getSource().sendFeedback(
								Component.translatable("wavechat.sound.test"));
						return 1;
					}).then(ClientCommandManager.literal("creeper").executes(ctx -> {
						NotificationSound.playTest(true);
						ctx.getSource().sendFeedback(
								Component.translatable("wavechat.sound.test_creeper"));
						return 1;
					})))
					.then(ClientCommandManager.literal("media")
							.then(ClientCommandManager.literal("clear").executes(ctx -> {
								int n = MediaStore.clearDisk();
								ctx.getSource().sendFeedback(
										Component.translatable("wavechat.media.cleared", n));
								return 1;
							}))
							.then(ClientCommandManager.literal("reset").executes(ctx -> {
								int n = ChatImageControls.resetAll();
								Minecraft.getInstance().gui.getChat().rescaleChat();
								ctx.getSource().sendFeedback(
										Component.translatable("wavechat.media.appearance_reset", n));
								return 1;
							}))
							.then(ClientCommandManager.literal("test")
									.then(ClientCommandManager.argument("id", StringArgumentType.string())
											.then(ClientCommandManager.argument("width", IntegerArgumentType.integer(1, 20000))
													.then(ClientCommandManager.argument("height", IntegerArgumentType.integer(1, 20000))
															.executes(ctx -> testImage(
																	StringArgumentType.getString(ctx, "id"),
																	IntegerArgumentType.getInteger(ctx, "width"),
																	IntegerArgumentType.getInteger(ctx, "height")))))))));
			// Used by the toast that pops up after a screenshot: a chat message cannot
			// run our code, but it can fire a client command, and this one opens the
			// composer with that screenshot.
		dispatcher.register(ClientCommandManager.literal("wcsend")
					.then(ClientCommandManager.argument("path", StringArgumentType.greedyString())
							.executes(ctx -> {
								ImageSources.sendFileToDiscordAsync(
										java.nio.file.Path.of(StringArgumentType.getString(ctx, "path")));
								return 1;
							})));
			dispatcher.register(ClientCommandManager.literal("wavechat")
					.executes(ctx -> openConfig()));
		});

		WaveMotes.LOGGER.info("[WaveChat] client initialised");
	}

	/**
	 * Injects a message carrying an image token into the local chat, without going
	 * through the server. Useful to test the renderer (and to debug one specific image).
	 */
	private static int testImage(String id, int width, int height) {
		Minecraft mc = Minecraft.getInstance();
		mc.execute(() -> mc.gui.getChat().addMessage(
				Component.literal("[img:" + id + ":" + width + "x" + height + "]")));
		return 1;
	}

	/** Puts the invitation in the chat bar, ready to send. */
	private static int invite(FabricClientCommandSource source) {
		Track track = MusicPlayer.track();
		if (track == null || !MusicPlayer.isPlaying()) {
			source.sendFeedback(Component.translatable("wavechat.music.nothing"));
			return 0;
		}
		if(track.local()){source.sendFeedback(Component.translatable("wavechat.music.local_only"));return 0;}
        String line = JamInvite.compose(track);
		// It is not sent on its own: an invitation is a message, and a message is
		// something you decide to send. It goes into the bar so it can be typed
		// around, which is what people do anyway.
		Minecraft mc = Minecraft.getInstance();
		nextTick(() -> mc.setScreen(new net.minecraft.client.gui.screens.ChatScreen(line)));
		return 1;
	}

	/** What has been listened to on this server, printed into the chat. */
	private static int musicStats(FabricClientCommandSource source) {
		source.sendFeedback(Component.translatable("wavechat.music.stats_loading"));
		java.util.concurrent.CompletableFuture.runAsync(() -> {
			try {
				String name = Minecraft.getInstance().getUser().getName();
				String raw = xyz.w4ve.wavemotes.client.music.JamDirectory.stats(name);
				if (raw == null) {
					Minecraft.getInstance().execute(() -> source.sendFeedback(
							Component.translatable("wavechat.hub.cannot_music")));
					return;
				}
				var json = com.google.gson.JsonParser.parseString(raw).getAsJsonObject();
				StringBuilder out = new StringBuilder();
				out.append("§b♪ §f").append(net.minecraft.client.resources.language.I18n.get("wavechat.music.stats_line",
						Math.round(json.get("minutes").getAsDouble() / 60),
						json.get("songs").getAsInt(), json.get("people").getAsInt()))
						.append("\n");
				out.append(top(json, "artists", "artist", "minutes", "§d" + net.minecraft.client.resources.language.I18n.get("wavechat.music.stats_artists")));
				out.append(top(json, "tracks", "title", "minutes", "§a" + net.minecraft.client.resources.language.I18n.get("wavechat.music.stats_tracks")));
				out.append(top(json, "listeners", "player", "minutes", "§e" + net.minecraft.client.resources.language.I18n.get("wavechat.music.stats_listeners")));
				out.append(top(json, "adders", "player", "songs", "§6" + net.minecraft.client.resources.language.I18n.get("wavechat.music.stats_adders")));
				if (json.has("duos") && json.getAsJsonArray("duos").size() > 0) {
					var duo = json.getAsJsonArray("duos").get(0).getAsJsonObject();
					out.append("§5" + net.minecraft.client.resources.language.I18n.get("wavechat.music.stats_duo") + ": §f").append(duo.get("a").getAsString()).append(" + ")
							.append(duo.get("b").getAsString()).append(" (")
							.append(Math.round(duo.get("minutes").getAsDouble()))
							.append(" min)");
				}
				String text = out.toString();
				Minecraft.getInstance().execute(() ->
						source.sendFeedback(Component.literal(text)));
			} catch (Exception e) {
				Minecraft.getInstance().execute(() -> source.sendFeedback(
						xyz.w4ve.wavemotes.client.WaveOops.about("CMD", e)));
			}
		});
		return 1;
	}

	/** One line of a top list, or nothing at all when there is nothing to show. */
	private static String top(com.google.gson.JsonObject json, String key, String nameField,
			String valueField, String title) {
		if (!json.has(key) || json.getAsJsonArray(key).isEmpty()) {
			return "";
		}
		StringBuilder line = new StringBuilder(title).append(": §f");
		var array = json.getAsJsonArray(key);
		for (int i = 0; i < Math.min(3, array.size()); i++) {
			var entry = array.get(i).getAsJsonObject();
			if (i > 0) {
				line.append("§7, §f");
			}
			line.append(entry.get(nameField).getAsString()).append(" §7(")
					.append(Math.round(entry.get(valueField).getAsDouble())).append(")");
		}
		return line.append("\n").toString();
	}

	/** Joins somebody's session: same track, same second. */
	private static int joinJam(FabricClientCommandSource source, String id, long epoch) {
		// The work lives in JamInvite: the button in a private message joins the
		// same way, and there is only one way to be wrong about it.
		JamInvite.join(id, epoch, source::sendFeedback);
		return 1;
	}

	/** Plays a file from this machine, to try the HUD before the server exists. */
	private static int playLocal(FabricClientCommandSource source, String path) {
		java.nio.file.Path file = MusicFiles.resolve(path);
		if (file == null) {
			source.sendFeedback(Component.literal("No encuentro " + path.trim()));
			return 0;
		}
		String name = file.getFileName().toString().replaceFirst("\\.[^.]+$", "");
		String art = null;
        for (String extension : new String[] {".png", ".jpg", ".jpeg", ".webp"}) {
			java.nio.file.Path candidate = file.resolveSibling(name + extension);
			if (java.nio.file.Files.isRegularFile(candidate)) {
				art = candidate.toString();
				break;
			}
		}
		double seconds = OggDuration.of(file);
		Track track = new Track(file.toString(), name, "", art, seconds);
		MusicService.playTrack(track,source::sendFeedback,played->{});
		source.sendFeedback(Component.literal("♪ " + name
				+ (seconds > 0 ? String.format(" (%d:%02d)", (int) seconds / 60, (int) seconds % 60) : "")));
		return 1;
	}

	/**
	 * Runs on the next client tick. A command runs inside the chat's Enter, and the
	 * chat closes right after with setScreen(null). mc.execute does not wait for
	 * that: on the render thread it runs at once, so every screen a command opened
	 * was closed before it was drawn (/wc, /wc dm, /wc music, /w4vechat; found
	 * with a real client on 21-dic).
	 */
	public static void nextTick(Runnable task) {
		NEXT_TICK.add(task);
	}

	private static final java.util.concurrent.ConcurrentLinkedQueue<Runnable> NEXT_TICK =
			new java.util.concurrent.ConcurrentLinkedQueue<>();

	private static int openConfig() {
		Minecraft mc = Minecraft.getInstance();
		nextTick(() -> mc.setScreen(new ConfigScreen(null)));
		return 1;
	}

	private static int openDms(String playerName) {
		Minecraft mc = Minecraft.getInstance();
		nextTick(() -> {
			if (playerName == null || mc.getConnection() == null) {
				mc.setScreen(new DirectMessagesScreen(null));
				return;
			}
			var info = mc.getConnection().getPlayerInfo(playerName);
			if (info == null) {
				mc.gui.getChat().addMessage(Component.translatable(
						"wavechat.dm.player_missing", playerName));
				return;
			}
			mc.setScreen(new DirectMessagesScreen(null,
					info.getProfile().getId().toString(), info.getProfile().getName()));
		});
		return 1;
	}
}
