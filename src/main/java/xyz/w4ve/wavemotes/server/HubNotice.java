package xyz.w4ve.wavemotes.server;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import xyz.w4ve.wavemotes.WaveMotes;

/**
 * Tells the ops why community chat is off ({@link HubDoctor} decides what).
 *
 * <p>Only ops: a player cannot fix an http address, and telling everybody
 * "community chat is broken" on every join would only make the server look
 * worse. Asked at start and every five minutes, off the server thread; an op
 * hears it on joining, and the ops online hear when it changes.
 */
final class HubNotice {

	private static final long EVERY_MINUTES = 5;
	/** Gamemaster: the level that can already change the server's settings. */
	private static final int OP_LEVEL = 2;

	private static volatile HubDoctor.Status status = HubDoctor.Status.OK;
	private static ScheduledExecutorService schedule;

	private HubNotice() {}

	/** Start watching. Nothing to watch (no pairing, nothing from W4VE) means nothing runs. */
	static synchronized void start(MinecraftServer server, ServerConfig config, IdentityBinding identity) {
		stop();
		String problem = config == null ? "" : config.w4veProblem();
		String hub = identity == null ? "" : identity.hub();
		if (problem.isEmpty() && hub.isEmpty()) {
			return;
		}
		HubDoctor.Fetch fetch = HubDoctor.http();
		ScheduledExecutorService runner = Executors.newSingleThreadScheduledExecutor(task -> {
			Thread thread = new Thread(task, "wavechat-hub-doctor");
			thread.setDaemon(true);
			return thread;
		});
		schedule = runner;
		runner.scheduleWithFixedDelay(() -> check(server, problem, hub, fetch), 0, EVERY_MINUTES, TimeUnit.MINUTES);
	}

	static synchronized void stop() {
		if (schedule != null) {
			schedule.shutdownNow();
			schedule = null;
		}
		status = HubDoctor.Status.OK;
	}

	private static void check(MinecraftServer server, String problem, String hub, HubDoctor.Fetch fetch) {
		HubDoctor.Status now;
		try {
			now = HubDoctor.current(problem, hub, fetch);
		} catch (RuntimeException unexpected) {
			return; // a diagnosis must never be what breaks the server
		}
		HubDoctor.Status before = status;
		if (now.sameAs(before)) {
			return;
		}
		status = now;
		if (now.ok()) {
			WaveMotes.LOGGER.info("[WaveChat] community chat is working");
		} else {
			WaveMotes.LOGGER.warn("[WaveChat] community chat is off: {}{}{}",
					now.code().isEmpty() ? "" : "[" + now.code() + "] ", now.detail(),
					now.fix().isEmpty() ? "" : ". Fix: " + now.fix());
		}
		// The first answer at start is not news to anybody online; a change is.
		boolean news = !now.ok() || !before.ok();
		if (news) {
			server.execute(() -> {
				for (ServerPlayer player : server.getPlayerList().getPlayers()) {
					if (isOp(player)) {
						tell(player, now, before);
					}
				}
			});
		}
	}

	/** On joining: an op hears what is wrong, everybody else hears nothing. */
	static void joined(ServerPlayer player) {
		HubDoctor.Status now = status;
		if (!now.ok() && isOp(player)) {
			tell(player, now, null);
		}
	}

	static boolean isOp(ServerPlayer player) {
		return player.hasPermissions(OP_LEVEL);
	}

	private static void tell(ServerPlayer player, HubDoctor.Status now, HubDoctor.Status before) {
		player.sendSystemMessage(message(now, before));
	}

	static Component message(HubDoctor.Status now, HubDoctor.Status before) {
		MutableComponent head = Component.literal("[WaveChat] ").withStyle(ChatFormatting.GOLD);
		if (now.ok()) {
			return head.append(Component.literal("Community chat is working again.").withStyle(ChatFormatting.GREEN));
		}
		MutableComponent line = head.append(Component.literal("Community chat is off: ").withStyle(ChatFormatting.RED));
		if (!now.code().isEmpty()) {
			line.append(Component.literal("[" + now.code() + "] ").withStyle(ChatFormatting.YELLOW));
		}
		line.append(Component.literal(now.detail()).withStyle(ChatFormatting.WHITE));
		if (!now.fix().isEmpty()) {
			String fix = now.fix();
			line.append(Component.literal("\nFix: ").withStyle(ChatFormatting.GRAY))
					.append(Component.literal(fix).withStyle(style -> style.withColor(ChatFormatting.AQUA)
							.withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, fix))
							.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
									Component.literal("Click to copy")))));
		}
		String docs = now.docs();
		line.append(Component.literal("\n"))
				.append(Component.literal("How to fix it").withStyle(style -> style.withColor(ChatFormatting.AQUA)
						.withUnderlined(true)
						.withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, docs))
						.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
								Component.literal(docs)))))
				.append(Component.literal("  (only ops see this)").withStyle(ChatFormatting.DARK_GRAY));
		return line;
	}
}
