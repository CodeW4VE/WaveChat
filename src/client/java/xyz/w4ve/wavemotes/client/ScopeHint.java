package xyz.w4ve.wavemotes.client;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

/**
 * The "this could be on here" hint, but only when there is a reason.
 *
 * <p>The problem: with the mod limited to a list, anyone joining MineWave by
 * IP, through their own domain or through a new subdomain gets nothing and
 * thinks it broke. Guessing by DNS helps, but it does not cover every case and
 * it can be confused by another server on the same machine.
 *
 * <p>The way out: <b>do not guess, wait for the proof</b>. A server whose chat
 * carries WaveChat tokens is, by definition, a server where WaveChat serves.
 * There (and only there) we offer to turn it on with one click. On any other
 * server, or on somebody's test server, that token never shows up and neither
 * does the hint.
 *
 * <p>Once per server and no more: if you ignored it, you already saw it.
 */
public final class ScopeHint {
	private ScopeHint() {}

	/** What gives away a server with the WaveChat bridge behind it. */
	private static final String TOKEN = "[img:";

	private static String hintedFor;

	/**
	 * How long a freshly joined server gets to announce its hub before the hint
	 * is offered. A server with WaveChat's server part announces itself a second
	 * or two after the join; offering before that said "WaveChat is off" on a
	 * server where it was about to turn on, and used up the once-per-server hint
	 * on a false alarm (seen in the native test bench, 14-dec).
	 */
	static final long NATIVE_GRACE_MS = 8000;
	private static volatile long joinedAt;

	/** Forgotten on server change, so we can offer it again on the next one. */
	public static void onJoin() {
		hintedFor = null;
		joinedAt = System.currentTimeMillis();
		String host = WaveChatScope.currentHost();
		// The official MineWave tunnel uses a loopback address. Offer the
		// existing opt-in without waiting for an image token, but only once the
		// server has had its chance to announce itself.
		if (("localhost".equals(host) || "127.0.0.1".equals(host)) && !WaveChatScope.active()) {
			later(host);
		}
	}

	/**
	 * Called with the plain text of every incoming line <b>only while the mod is
	 * off here</b>. Cheap on purpose: a {@code contains} over text that was
	 * already in memory.
	 */
	public static void inspect(String flat) {
		if (flat == null || flat.indexOf(TOKEN) < 0) {
			return;
		}
		String host = WaveChatScope.currentHost();
		if (System.currentTimeMillis() - joinedAt < NATIVE_GRACE_MS) {
			// The history that arrives right after joining can carry images before
			// the hub has announced itself: same wait as above.
			later(host);
		} else {
			offer(host);
		}
	}

	/** Offers it after the grace period, if this is still the server and still off. */
	private static void later(String host) {
		if (host == null) {
			return;
		}
		long joined = joinedAt;
		java.util.concurrent.CompletableFuture.delayedExecutor(
						Math.max(0, joined + NATIVE_GRACE_MS - System.currentTimeMillis()),
						java.util.concurrent.TimeUnit.MILLISECONDS)
				.execute(() -> {
					Minecraft mc = Minecraft.getInstance();
					if (mc != null) {
						mc.execute(() -> {
							if (joined == joinedAt && host.equals(WaveChatScope.currentHost())) {
								offer(host);
							}
						});
					}
				});
	}

	private static void offer(String host) {
		if (host == null || host.equals(hintedFor) || WaveChatScope.active()) {
			return;
		}
		WaveMotesConfig cfg = WaveMotesConfig.get();
		if (cfg.promptedServers.contains(host)) {
			return;
		}
		hintedFor = host;
		cfg.promptedServers.add(host);
		cfg.save();
		show(host);
	}

	private static void show(String host) {
		Minecraft mc = Minecraft.getInstance();
		if (mc == null || mc.gui == null) {
			return;
		}
		Component action = Component.translatable("wavechat.scope.turn_on")
				.withStyle(Style.EMPTY
						.withColor(ChatFormatting.AQUA)
						.withUnderlined(true)
						// The command is client-side, so the click sends nothing to the
						// server: the mod itself handles it.
						.withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/wc here")));
		mc.gui.getChat().addMessage(Component.translatable("wavechat.scope.offer", host, action)
				.withStyle(ChatFormatting.GRAY));
	}
}
