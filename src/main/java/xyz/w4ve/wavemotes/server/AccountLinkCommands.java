package xyz.w4ve.wavemotes.server;

import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.StringArgumentType;

import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.net.URI;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * {@code /link} and {@code /unlink}: tying a player's Minecraft account to their
 * Discord account, the game half.
 *
 * <p>They are server commands on purpose, not client ones: every player has
 * them, with the mod or without it, because linking is what decides whose
 * mention pings whom and which Discord channels a screenshot can go to, and a
 * player without the mod is still a member of the community.
 *
 * <p>Who the player is comes from the connection, signed by this server's W4VE
 * pairing; nothing the player types names an account. The other half is
 * {@code /link} in Discord, answered by the community's bot.
 *
 * <p>Everything that talks to the hub runs off the server thread: a slow
 * network must never be a slow tick.
 */
public final class AccountLinkCommands {

	private AccountLinkCommands() {}

	private enum Action { CODE, CONFIRM, UNLINK }

	/** One worker and a short queue: linking is rare, and a flood is refused, not queued. */
	private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS,
			new ArrayBlockingQueue<>(16), task -> {
				Thread thread = new Thread(task, "wavechat-account-link");
				thread.setDaemon(true);
				return thread;
			});

	private static final Map<UUID, Long> LAST = new ConcurrentHashMap<>();
	private static final long GAP_MILLIS = 2000;

	public static void register() {
		CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> {
			dispatcher.register(Commands.literal("link")
					.executes(context -> start(context.getSource(), Action.CODE, null))
					.then(Commands.argument("code", StringArgumentType.greedyString())
							.executes(context -> start(context.getSource(), Action.CONFIRM,
									StringArgumentType.getString(context, "code")))));
			dispatcher.register(Commands.literal("unlink")
					.executes(context -> start(context.getSource(), Action.UNLINK, null)));
		});
	}

	private static int start(CommandSourceStack source, Action action, String code) {
		ServerPlayer player = source.getPlayer();
		if (player == null) {
			source.sendFailure(Component.literal("Only a player can link their own account."));
			return 0;
		}
		IdentityBinding binding = ServerSide.identityBinding();
		if (binding == null) {
			source.sendFailure(Component.literal("This server's WaveChat is not set up yet, "
					+ "so accounts cannot be linked here."));
			return 0;
		}
		long now = System.currentTimeMillis();
		Long previous = LAST.get(player.getUUID());
		if (previous != null && now - previous < GAP_MILLIS) {
			return 0;
		}
		LAST.put(player.getUUID(), now);
		String connection = ServerSide.connectionContext(player);
		String proof;
		try {
			proof = binding.proof(player.getUUID(), player.getGameProfile().getName(), connection, now / 1000L);
		} catch (IllegalArgumentException invalid) {
			source.sendFailure(Component.literal("Linking is not available right now."));
			return 0;
		}
		MinecraftServer server = source.getServer();
		UUID who = player.getUUID();
		try {
			WORKER.execute(() -> {
				Component answer = ask(binding.hub(), proof, action, code);
				server.execute(() -> {
					// Only the connection that asked: a player who left and came
					// back meanwhile must not get the old one's code (review).
					ServerPlayer still = server.getPlayerList().getPlayer(who);
					if (still != null && ServerSide.connectionContext(still).equals(connection)) {
						still.sendSystemMessage(answer);
						if (action == Action.UNLINK) ServerSide.enforceLink(still);
					}
				});
			});
		} catch (RejectedExecutionException busy) {
			source.sendFailure(Component.literal("Linking is busy, try again in a moment."));
			return 0;
		}
		if (action == Action.CODE) {
			source.sendSystemMessage(Component.literal("Getting your link code...")
					.withStyle(ChatFormatting.GRAY));
		}
		return 1;
	}

	/** The whole conversation with the hub, and what the player reads after it. */
	static Component ask(String hub, String proof, Action action, String code) {
		try {
			JsonObject body = new JsonObject();
			body.addProperty("proof", proof);
			String token = NativeHttp.request(URI.create(hub + "/v2/chat/session"), "", body)
					.get("token").getAsString();
			switch (action) {
				case CODE -> {
					String fresh = NativeHttp.request(URI.create(hub + "/v2/link/code"), token, new JsonObject())
							.get("code").getAsString();
					return codeMessage(fresh);
				}
				case CONFIRM -> {
					JsonObject confirm = new JsonObject();
					confirm.addProperty("code", code == null ? "" : code.trim());
					JsonObject link = NativeHttp.request(URI.create(hub + "/v2/link/confirm"), token, confirm);
					return Component.literal("Linked to the Discord account ")
							.append(Component.literal(link.get("discord_name").getAsString())
									.withStyle(ChatFormatting.AQUA))
							.append(". /unlink undoes it.").withStyle(ChatFormatting.GREEN);
				}
				default -> {
					boolean removed = NativeHttp.request(URI.create(hub + "/v2/link/remove"), token,
							new JsonObject()).get("removed").getAsBoolean();
					return Component.literal(removed ? "Unlinked. Your Minecraft and Discord accounts are separate again."
							: "This account is not linked to any Discord account.");
				}
			}
		} catch (NativeHttp.Refused refused) {
			return Component.literal(switch (refused.status) {
				case 400 -> "A link code is six letters and numbers, like 4K7-29P.";
				case 403 -> "That code is not valid or has expired. Run /link in Discord to get a new one.";
				case 429 -> "Too many wrong codes. Wait a few minutes and try again.";
				default -> "Linking is not available right now. Try again in a minute.";
			}).withStyle(ChatFormatting.RED);
		} catch (Exception unavailable) {
			return Component.literal("Linking is not available right now. Try again in a minute.")
					.withStyle(ChatFormatting.RED);
		}
	}

	/** The code, big enough to read, and one click to copy it. */
	static Component codeMessage(String code) {
		MutableComponent copyable = Component.literal(code).withStyle(style -> style
				.withColor(ChatFormatting.AQUA).withBold(true)
				.withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, code))
				.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
						Component.literal("Click to copy"))));
		return Component.literal("Your link code: ").append(copyable)
				.append(Component.literal(" (10 minutes)\nIn Discord, run ").withStyle(ChatFormatting.GRAY))
				.append(Component.literal("/link " + code).withStyle(ChatFormatting.WHITE))
				.append(Component.literal(" to finish.").withStyle(ChatFormatting.GRAY));
	}
}
