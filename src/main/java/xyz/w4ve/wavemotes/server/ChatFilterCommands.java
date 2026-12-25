package xyz.w4ve.wavemotes.server;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;

import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.net.URI;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * {@code /chat <server> off|forever|on}: not seeing one server's chat here.
 *
 * <p>The MineWave habit ({@code !!chat cmp off}) made general: {@code off}
 * lasts until you leave, {@code forever} until you say {@code on}. It is a
 * server command, so it works with the mod or without it, and it is per
 * player: nobody else's chat changes. The choice is kept by the hub, which is
 * what decides who receives a message, so it holds on every delivery path.
 */
public final class ChatFilterCommands {

	private ChatFilterCommands() {}

	private enum Mode {
		OFF("session"), FOREVER("forever"), ON("on"), LIST("");
		final String wire;
		Mode(String wire) { this.wire = wire; }
	}

	private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS,
			new ArrayBlockingQueue<>(32), task -> {
				Thread thread = new Thread(task, "wavechat-chat-filters");
				thread.setDaemon(true);
				return thread;
			});

	private static final Map<UUID, Long> LAST = new ConcurrentHashMap<>();
	private static final long GAP_MILLIS = 1000;

	public static void register() {
		CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> {
			LiteralArgumentBuilder<CommandSourceStack> chat = Commands.literal("chat")
					.executes(context -> start(context.getSource(), null, Mode.LIST));
			// MineWave's words work as they always did with !!chat: "list",
			// and "off forever" as well as the shorter "forever".
			chat.then(Commands.literal("list").executes(context -> start(context.getSource(), null, Mode.LIST)));
			chat.then(Commands.argument("server", StringArgumentType.word())
					.suggests((context, builder) -> SharedSuggestionProvider.suggest(CommunityServers.others(), builder))
					.executes(context -> start(context.getSource(),
							StringArgumentType.getString(context, "server"), Mode.LIST))
					.then(Commands.literal("off").executes(context -> start(context.getSource(),
							StringArgumentType.getString(context, "server"), Mode.OFF))
							.then(Commands.literal("forever").executes(context -> start(context.getSource(),
									StringArgumentType.getString(context, "server"), Mode.FOREVER))))
					.then(Commands.literal("forever").executes(context -> start(context.getSource(),
							StringArgumentType.getString(context, "server"), Mode.FOREVER)))
					.then(Commands.literal("on").executes(context -> start(context.getSource(),
							StringArgumentType.getString(context, "server"), Mode.ON))));
			dispatcher.register(chat);
		});
	}

	private static int start(CommandSourceStack source, String name, Mode mode) {
		ServerPlayer player = source.getPlayer();
		if (player == null) {
			source.sendFailure(Component.literal("Only a player can choose which chat they see."));
			return 0;
		}
		IdentityBinding binding = ServerSide.identityBinding();
		if (binding == null) {
			source.sendFailure(Component.literal("This server is not part of a community, so there is no other chat to hide."));
			return 0;
		}
		long now = System.currentTimeMillis();
		Long previous = LAST.get(player.getUUID());
		if (previous != null && now - previous < GAP_MILLIS) return 0;
		LAST.put(player.getUUID(), now);
		String proof;
		String connection = ServerSide.connectionContext(player);
		try {
			proof = binding.proof(player.getUUID(), player.getGameProfile().getName(),
					connection, now / 1000L);
		} catch (IllegalArgumentException invalid) {
			source.sendFailure(Component.literal("Chat choices are not available right now."));
			return 0;
		}
		MinecraftServer server = source.getServer();
		UUID who = player.getUUID();
		try {
			WORKER.execute(() -> {
				Component answer = ask(binding, proof, name, mode);
				server.execute(() -> {
					ServerPlayer still = server.getPlayerList().getPlayer(who);
					if (still != null && ServerSide.connectionContext(still).equals(connection)) still.sendSystemMessage(answer);
				});
			});
		} catch (RejectedExecutionException busy) {
			source.sendFailure(Component.literal("Busy, try again in a moment."));
			return 0;
		}
		return 1;
	}

	static Component ask(IdentityBinding binding, String proof, String name, Mode mode) {
		try {
			CommunityServers.refresh();
			String origin = null;
			if (name != null) {
				origin = CommunityServers.instance(name);
				if (origin == null) {
					return unknown(name);
				}
				if (origin.equals(binding.instance())) {
					return Component.literal("That is this server. /chat " + name + " is for hiding another server's chat here.")
							.withStyle(ChatFormatting.YELLOW);
				}
			}
			JsonObject session = new JsonObject();
			session.addProperty("proof", proof);
			String token = NativeHttp.request(URI.create(binding.hub() + "/v2/chat/session"), "", session)
					.get("token").getAsString();
			JsonObject state;
			if (mode == Mode.LIST) {
				state = NativeHttp.request(URI.create(binding.hub() + "/v2/chat/filters"), token, null);
			} else {
				JsonObject body = new JsonObject();
				body.addProperty("origin", origin);
				body.addProperty("mode", mode.wire);
				state = NativeHttp.request(URI.create(binding.hub() + "/v2/chat/filters"), token, body);
			}
			Map<String, Boolean> hidden = new HashMap<>();
			for (JsonElement row : state.getAsJsonArray("filters")) {
				JsonObject filter = row.getAsJsonObject();
				hidden.put(filter.get("origin").getAsString(), filter.get("permanent").getAsBoolean());
			}
			return switch (mode) {
				case OFF -> Component.literal("You will not see " + name + "'s chat here until you leave. ")
						.withStyle(ChatFormatting.GRAY).append(undo(name));
				case FOREVER -> Component.literal("You will not see " + name + "'s chat here, also next time. ")
						.withStyle(ChatFormatting.GRAY).append(undo(name));
				case ON -> Component.literal("You see " + name + "'s chat here again.").withStyle(ChatFormatting.GREEN);
				case LIST -> name != null ? one(name, hidden.get(origin)) : list(hidden);
			};
		} catch (NativeHttp.Refused refused) {
			return Component.literal(switch (refused.status) {
				case 409 -> "You are hiding too many servers already. Turn one back on with /chat <server> on.";
				case 404 -> "This community's hub is too old for /chat. Its operator can update WaveChat.";
				default -> "Chat choices are not available right now. Try again in a minute.";
			}).withStyle(ChatFormatting.RED);
		} catch (Exception unavailable) {
			return Component.literal("Chat choices are not available right now. Try again in a minute.")
					.withStyle(ChatFormatting.RED);
		}
	}

	private static Component unknown(String name) {
		var others = CommunityServers.others();
		if (others.isEmpty()) {
			return Component.literal("There is no other server in this community yet.").withStyle(ChatFormatting.YELLOW);
		}
		return Component.literal("There is no server called " + name + ". The others are: "
				+ String.join(", ", others) + ".").withStyle(ChatFormatting.YELLOW);
	}

	private static Component one(String name, Boolean permanent) {
		if (permanent == null) {
			return Component.literal("You see " + name + "'s chat here. ").withStyle(ChatFormatting.GRAY)
					.append(button("[hide]", "/chat " + name + " off", "Until you leave"));
		}
		return Component.literal("You are hiding " + name + "'s chat" + (permanent ? " for good. " : " until you leave. "))
				.withStyle(ChatFormatting.GRAY).append(undo(name));
	}

	private static Component list(Map<String, Boolean> hidden) {
		var others = CommunityServers.others();
		if (others.isEmpty()) {
			return Component.literal("There is no other server in this community yet.").withStyle(ChatFormatting.GRAY);
		}
		MutableComponent out = Component.literal("Chat from the other servers:").withStyle(ChatFormatting.GRAY);
		for (String name : others) {
			Boolean permanent = hidden.get(CommunityServers.instance(name));
			out.append(Component.literal("\n  " + name + "  ").withStyle(ChatFormatting.WHITE));
			if (permanent == null) {
				out.append(Component.literal("shown ").withStyle(ChatFormatting.GREEN))
						.append(button("[hide]", "/chat " + name + " off", "Until you leave"));
			} else {
				out.append(Component.literal(permanent ? "hidden for good " : "hidden until you leave ")
						.withStyle(ChatFormatting.DARK_GRAY)).append(undo(name));
			}
		}
		return out;
	}

	private static Component undo(String name) {
		return button("[show again]", "/chat " + name + " on", "/chat " + name + " on");
	}

	private static MutableComponent button(String label, String command, String hover) {
		return Component.literal(label).withStyle(style -> style.withColor(ChatFormatting.AQUA)
				.withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command))
				.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(hover))));
	}
}
