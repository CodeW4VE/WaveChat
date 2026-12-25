package xyz.w4ve.wavemotes.client.music;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import xyz.w4ve.wavemotes.WaveMotes;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Inviting somebody to listen along, through the chat.
 *
 * <p>The whole trick is that a listening session is only two things: which track
 * and when it started. So the invitation <b>is</b> the session. Nothing is kept
 * on the server, there is no room to create or leave, and somebody who joins
 * twenty seconds late lands twenty seconds in, because each client works the
 * offset out from the same instant.
 *
 * <p>It travels as readable text with a token on the end, the same shape the
 * image tokens already use: with the mod you get a clickable button, without it
 * you still read who is listening to what. And since it is ordinary chat, it
 * crosses the bridge to Discord and reaches the other servers for free.
 */
public final class JamInvite {
	private JamInvite() {}

	/** {@code [jam:<id>:<epoch millis>]} */
	private static final Pattern TOKEN = Pattern.compile("\\[jam:([A-Za-z0-9_-]{1,64}):(\\d{10,16})]");

	/** Builds the line that gets sent to chat. */
	public static String compose(Track track) {
		if (track == null || track.local()) {
			return "";
		}
		String title = track.title().replace('[', '(').replace(']', ')');
		if (title.length() > 60) {
			title = title.substring(0, 57) + "...";
		}
		return "♪ " + title + " [jam:" + MusicService.safeName(track.id()) + ":"
				+ MusicPlayer.sessionEpoch() + "]";
	}

	/** An invitation, once it has been read: which track and when it started. */
	public record Session(String id, long epoch) {}

	/** The invitation inside a line, or null if there is not one. */
	public static Session find(String text) {
		if (text == null) {
			return null;
		}
		Matcher matcher = TOKEN.matcher(text);
		if (!matcher.find()) {
			return null;
		}
		try {
			return new Session(matcher.group(1), Long.parseLong(matcher.group(2)));
		} catch (NumberFormatException e) {
			return null;
		}
	}

	/** The same line with the token taken out, which is what a person reads. */
	public static String strip(String text) {
		return text == null ? "" : TOKEN.matcher(text).replaceAll("").strip();
	}

	/**
	 * Puts on what somebody else is listening to, from the same second.
	 *
	 * <p>Lives here and not in the command because there is more than one way in
	 * now: the button in chat, and the one in a private message. The command is
	 * one caller of this, not its owner.
	 *
	 * @param feedback told what is happening, in whatever way the caller shows it
	 */
	public static void join(String id, long epoch, java.util.function.Consumer<Component> feedback) {
		join(id, epoch, "", "", feedback);
	}

	/**
	 * The same, told what the song is called.
	 *
	 * <p>Without this the title was the video id: joining somebody's jam showed
	 * "0PVfxPI9gBU" where a name belongs, because the only thing an invitation
	 * carries is an id and the name was thrown away on the way in. The room knows
	 * the title — whoever put the song on looked it up — so it travels with it.
	 */
	public static void join(String id, long epoch, String title, String artist,
			java.util.function.Consumer<Component> feedback) {
		joinWithTicket(id,epoch,title,artist,false,0,()->true,feedback,MusicService.claimManualJoin());
	}

	public static void join(String id, long epoch, String title, String artist,
			boolean paused, double position, java.util.function.BooleanSupplier current,
			java.util.function.Consumer<Component> feedback) {
        joinWithTicket(id,epoch,title,artist,paused,position,current,feedback,MusicService.claimJoin());
    }
    private static void joinWithTicket(String id,long epoch,String title,String artist,boolean paused,double position,
            java.util.function.BooleanSupplier current,java.util.function.Consumer<Component> feedback,long ticket){
		Track known = MusicPlayer.track();
		Track track = known != null && known.id().equals(id) ? known
				: new Track(id, title == null || title.isBlank() ? id : title,
						artist == null ? "" : artist, null, 0);
		feedback.accept(Component.translatable("wavechat.music.joining"));
		java.util.concurrent.CompletableFuture.runAsync(() -> {
            boolean scheduled=false;
			try {
                if(!current.getAsBoolean()||!MusicService.current(ticket))return;
				// Fetched the same way as any other song, which means falling back
				// to this computer when the server does not have it. It used to ask
				// the server and stop there, so pressing somebody's invitation
				// answered "HTTP 404" for a song that plainly existed: they were
				// listening to it, it just had not finished being shared yet.
				// Given a real name if the invitation did not carry one: an
				// invitation is only an id and an instant, so without this the
				// record in the corner reads "H1M3boFfeng".
				Track full = MusicService.withName(track);
				java.nio.file.Path file = MusicService.cached(id);
				if (file == null) {
					file = MusicService.fetch(full,ticket);
				}
				double seconds = OggDuration.of(file);
				// **Not joined past its own end.** An invitation carries the
				// instant a song started, and if enough time has gone by that
				// instant points past the last note: the track would finish the
				// moment it began, the room would still be announcing it, and it
				// would be joined again, over and over. That is the same song
				// repeating for ever.
				if (!paused && seconds > 0 && (System.currentTimeMillis() - epoch) / 1000.0
						> seconds - 1) {
					WaveMotes.LOGGER.debug("[WaveChat] not joining {}: it is over",
							full.title());
					return;
				}
				java.nio.file.Path ready = file;
				Track playing = new Track(id, full.title(), full.artist(),
						full.artUrl(), seconds);
				net.minecraft.client.Minecraft.getInstance().execute(() -> {
                    try{
                        if(!current.getAsBoolean()||!MusicService.current(ticket))return;
                        if(paused)MusicPlayer.joinPaused(()->java.nio.file.Files.newInputStream(ready),position,seconds,playing);
                        else MusicPlayer.join(()->java.nio.file.Files.newInputStream(ready),epoch,seconds,playing);
                    }finally{MusicService.finishJoin(ticket);}
				});scheduled=true;
			} catch (Exception e) {
                if(!current.getAsBoolean()||!MusicService.current(ticket))return;
				xyz.w4ve.wavemotes.WaveMotes.LOGGER.warn(
						"[WaveChat] could not join the jam: {}", e.toString());
				feedback.accept(xyz.w4ve.wavemotes.client.WaveOops.about("JOIN", e));
			}finally{if(!scheduled)MusicService.finishJoin(ticket);}
		});
	}

	/** True if the line carries an invitation, so chat can skip the work. */
	public static boolean present(String flat) {
		return flat != null && flat.contains("[jam:");
	}

	/**
	 * Turns the token into a button. The rest of the line is left exactly as it
	 * is, so whoever sent it still reads the same.
	 */
	public static Component decorate(Component in) {
		if (in == null || !present(in.getString())) {
			return in;
		}
		MutableComponent out = Component.empty();
		in.visit((style, text) -> {
			Matcher matcher = TOKEN.matcher(text);
			int last = 0;
			while (matcher.find()) {
				if (matcher.start() > last) {
					out.append(Component.literal(text.substring(last, matcher.start()))
							.withStyle(style));
				}
				out.append(button(matcher.group(1), matcher.group(2)));
				last = matcher.end();
			}
			if (last < text.length()) {
				out.append(Component.literal(text.substring(last)).withStyle(style));
			}
			return java.util.Optional.empty();
		}, Style.EMPTY);
		return out;
	}

	private static Component button(String id, String epoch) {
		// A ClickEvent can only run a command, which is why joining is a command and
		// not just a method. Being a client command, nothing is sent to the server.
		return Component.translatable("wavechat.music.join_button")
				.withStyle(style -> style
						.withColor(ChatFormatting.AQUA)
						.withUnderlined(true)
						.withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,
								"/wc music join " + id + " " + epoch))
						.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
								Component.translatable("wavechat.music.join_hint"))));
	}
}
