package xyz.w4ve.wavemotes.client.music;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;

import xyz.w4ve.wavemotes.client.WaveMotesConfig;

import java.io.InputStream;
import java.util.concurrent.Callable;

/**
 * What is playing right now, and the handle to move the needle.
 *
 * <p>Scrubbing is the thing a Discord music bot cannot really give you: there
 * the bot holds the audio and has to rewind and re-send the stream, so seeking
 * is slow when it exists at all. Here every client already has the track, so
 * moving the needle is local and costs the quarter of a second it takes to
 * decode and drop what is skipped.
 *
 * <p><b>A session seek is one number.</b> Everyone is told "this track started
 * at instant T"; jumping thirty seconds forward for everybody is subtracting
 * thirty seconds from T and letting each client work it out again. That is why
 * {@link #seekTo(double)} returns the new reference: it is the only thing the
 * server has to pass around.
 */
public final class MusicPlayer {
	private MusicPlayer() {}

	/** Seconds a nudge moves, the same in both directions. */
	public static final double NUDGE_SECONDS = 10.0;

	private static volatile MusicStream current;
	private static volatile Callable<InputStream> source;
	private static volatile float volume = 0.7F;
	private static volatile double length;
	private static volatile Track track;
	/** When the current "fetch the next one" started, for the timeout above. */
	private static volatile long advancingSince;
	/** The stream that already started the next track, so it cannot do it twice. */
	private static volatile MusicStream handedOverFrom;
	private static volatile boolean queueHeld;

	/**
	 * Starts a track that began at a given instant.
	 *
	 * @param lengthSeconds how long the track is, to keep the needle inside it;
	 *                      0 if unknown
	 */
	public static synchronized void start(Callable<InputStream> from, long startedAtEpochMs,
			double lengthSeconds) {
		start(from, startedAtEpochMs, lengthSeconds, track);
	}

	/** Same, saying what the track is so the HUD has something to show. */
	public static synchronized void start(Callable<InputStream> from, long startedAtEpochMs,
			double lengthSeconds, Track playing) {
		playFrom(from, 0.0, lengthSeconds, playing);
		sayItCanBeMoved();
	}

	/**
	 * Says once, ever, that the record in the corner can be moved.
	 *
	 * <p>The button that does it is called "Move record" and has a tooltip, and
	 * neither of those helps somebody who never looked at that part of the
	 * screen. One line, the first time music ever plays, is the only moment when
	 * whoever is reading it is looking at the record it talks about.
	 */
	private static void sayItCanBeMoved() {
		var config = WaveMotesConfig.get();
		if (config.musicHudHintShown || !config.musicHudEnabled) {
			return;
		}
		config.musicHudHintShown = true;
		config.save();
		Minecraft mc = Minecraft.getInstance();
		mc.execute(() -> {
			if (mc.gui != null) {
				mc.gui.getChat().addMessage(Component.translatable("wavechat.music.hud_hint")
						.withStyle(net.minecraft.ChatFormatting.GRAY));
			}
		});
	}

	/**
	 * Plays a track from a given second. This is the normal path, and it does
	 * <b>not</b> chase any clock.
	 *
	 * <p>It used to, and that ate the first second of every track: opening the
	 * sound card takes about that long, and a needle that chases the clock lands
	 * wherever the card finished opening. Chasing is only right when joining a
	 * session that is already playing, which is {@link #join}.
	 */
	public static synchronized void playFrom(Callable<InputStream> from, double fromSeconds,
			double lengthSeconds, Track playing) {
        playFrom(from,fromSeconds,lengthSeconds,playing,false);
    }
    private static synchronized void playFrom(Callable<InputStream> from,double fromSeconds,double lengthSeconds,Track playing,boolean held){
		stop();
		source = from;
		length = lengthSeconds;
		track = playing;
		queueHeld = false;
		current=held?MusicStream.playPaused(from,fromSeconds,effectiveVolume()):MusicStream.play(from,fromSeconds,effectiveVolume());
		MusicQueue.remember(playing);
		// The room hears about it now rather than on the next beat: waiting up to
		// fifteen seconds means fifteen seconds of a jam playing two things.
		JamPresence.speakNow();
		// Something is playing again, so the queue is free to move on when THIS
		// one ends. Released here and nowhere else because this is the one line
		// every way of starting a track goes through, however it was asked for.
		advancing = false;
	}

	/**
	 * Joins a track already playing elsewhere. Here chasing the clock is exactly
	 * what is wanted: the point is to land on the same second as everybody else,
	 * however long this machine takes to get going.
	 */
	public static synchronized void join(Callable<InputStream> from, long startedAtEpochMs,
			double lengthSeconds, Track playing) {
		stop();
		source = from;
		length = lengthSeconds;
		track = playing;
        queueHeld=false;advancing=false;
		current = MusicStream.playSession(from, startedAtEpochMs, effectiveVolume());
        MusicQueue.remember(playing);
	}

	/** What is playing, or null. */
	public static synchronized void joinPaused(Callable<InputStream> from,double at,double lengthSeconds,Track playing){
        stop();source=from;length=lengthSeconds;track=playing;queueHeld=false;advancing=false;
        current=MusicStream.playPaused(from,clampToTrack(at),effectiveVolume());MusicQueue.remember(playing);
    }
    public static Track track() {
		return track;
	}

	/**
	 * Moves the needle.
	 *
	 * <p>It deliberately returns nothing. It used to hand back the new reference
	 * instant, and that number was <b>wrong by however long the sound card takes
	 * to open</b>, because it was worked out before a single sample had played;
	 * sharing it left the others half a second ahead. Whoever wants to share the
	 * session asks {@link #sessionEpoch()}, which is worked out from the needle
	 * and is therefore right whenever it is asked.
	 */
	/** Moving the needle is news for the room too, and it travels the same way. */
	public static synchronized void seekTo(double seconds) {
		double target=clampToTrack(seconds);boolean held=paused();
        if(source!=null)playFrom(source,target,length,track,held);
	}

	/** Forward or back by {@link #NUDGE_SECONDS}, from where it is now. */
    public static synchronized void followPaused(double seconds){
        if(source==null)return;double target=clampToTrack(seconds);stop();current=MusicStream.playPaused(source,target,effectiveVolume());
    }

	public static void nudge(double deltaSeconds) {
		seekTo(position() + deltaSeconds);
	}

	/** Follows a seek somebody else did: same track, new reference. */
	public static synchronized void followSession(long startedAtEpochMs) {
		if (source == null) {
			return;
		}
		join(source, startedAtEpochMs, length, track);
	}

	/** True once sound is really coming out, not just about to. */
	public static boolean isSounding() {
		MusicStream stream = current;
		return stream != null && stream.isSounding();
	}

	/**
	 * Keeps the volume in step with the game's own sliders. Call it from the
	 * client tick: somebody who moves the master slider while a track is playing
	 * has to hear it move.
	 */
	public static void tick() {
		MusicStream stream = current;
		if (stream != null) {
            stream.setVolume(effectiveVolume());
            if(stream.finished()&&stream.error()!=null&&!queueHeld){
                queueHeld=true;advancing=false;if(track!=null)MusicQueue.pushFront(track);
            }
			// Only a track that reached its end starts the next one. Pressing stop
			// has to mean stop, not "skip to the following song".
			// **A track may hand over exactly once.** The guard used to be a plain
			// flag, and a flag can be put down by anything: pressing play while a
			// finished track was still on screen let the same dead stream pull
			// song after song, so an album emptied its own queue one row at a
			// time. Tying it to the stream itself cannot be raced, because the
			// stream that already handed over is never the current one again.
			if (stream != handedOverFrom && shouldAdvance(stream.completed(),
					advancing, advancingSince, System.currentTimeMillis())) {
				handedOverFrom = stream;
				// **In a jam, only one person moves the room on.** Everybody's
				// track ends at the same second, and if everybody then took the
				// next song out of their OWN queue the room would split into as
				// many songs as there are people: the queues are not the same
				// list. Whoever is not the one with something queued simply waits
				// and follows whatever the room puts on next.
				if (!JamPresence.room().isEmpty() && MusicQueue.size() == 0) {
					stop();
					return;
				}
				advancing = true;
				advancingSince = System.currentTimeMillis();
				Track next = MusicQueue.poll();
				if (next != null) {
					// The flag stays UP until something actually starts playing,
					// which is what start() does. It used to be dropped right here,
					// and since fetching a track is asynchronous the next tick (a
					// twentieth of a second later) saw the same finished stream and
					// took another song, and the next one another: a fourteen track
					// album emptied its queue in under a second and fourteen
					// downloads raced each other. Whichever won played, which is why
					// records came out shuffled and the queue looked deleted.
					MusicService.playNext(next);
				} else {
					stop();
					advancing = false;
				}
			}
		}
	}

	/**
	 * Whether this is the moment to start the next track.
	 *
	 * <p>Its own method so a harness can ask the question without a sound card.
	 * The timeout is the safety net: if a fetch dies in a way that never reaches
	 * {@link #start} the queue would be stuck for ever, and silence with songs
	 * waiting is worse than trying again.
	 */
	public static boolean shouldAdvance(boolean completed, boolean busy, long since, long now) {
		if (!completed) {
			return false;
		}
		return !busy || now - since > ADVANCE_TIMEOUT_MILLIS;
	}

	/** Told that the fetch failed and no song is coming, so the queue can try again. */
	static void advanceGaveUp() {
		advancing = false;
	}

	static void queueFailed() {
		queueHeld = true;
		advancing = false;
	}

	public static boolean queueHeld() { return queueHeld; }

	/** Long enough for the slowest fetch, short enough not to strand a queue. */
	public static final long ADVANCE_TIMEOUT_MILLIS = 120_000;

	/** Guards against the tick firing again while the next track is being set up. */
	private static volatile boolean advancing;

	/**
	 * What actually comes out: our slider times the game's master.
	 *
	 * <p>This is not a nicety. The music does not go through Minecraft's mixer, so
	 * without it somebody who drags the master slider to zero, or mutes the game
	 * to take a call, would still hear us playing. Reading the master costs
	 * nothing and it is what everyone expects that slider to do.
	 */
	public static float effectiveVolume() {
		return volume * masterVolume();
	}

	private static float masterVolume() {
		try {
			Minecraft mc = Minecraft.getInstance();
			return mc == null ? 1.0F : mc.options.getSoundSourceVolume(SoundSource.MASTER);
		} catch (Throwable ignored) {
			// Outside the game (harnesses) there is no master to honour.
			return 1.0F;
		}
	}

	public static double position() {
		MusicStream stream = current;
		if (stream == null) {
			return 0.0;
		}
		double at = stream.positionSeconds();
		// Never past the end. The length comes from whoever described the song and
		// the audio is whatever the file turned out to be, so the two disagree by
		// a few seconds often enough: "9:52 / 9:44" reads like a bug even though
		// the music is perfectly fine.
		return length > 0 ? Math.min(at, length) : at;
	}

	/** 0 to 1 along the track, for the progress bar. 0 when the length is unknown. */
	public static float progress() {
		double total = length;
		return total <= 0.0 ? 0.0F : (float) Math.max(0.0, Math.min(1.0, position() / total));
	}

	public static double length() {
		return length;
	}

	/**
	 * The instant this track started, on everybody's clock. Worked out from the
	 * needle instead of stored, so it stays right after a seek without anyone
	 * having to remember to update it.
	 */
	public static long sessionEpoch() {
		return System.currentTimeMillis() - (long) (position() * 1000.0);
	}

	/**
	 * Drops this song and starts whatever is next.
	 *
	 * <p>Not the same as stopping, which is why it is its own button: stopping
	 * means the music is over, and skipping means this one is. The queue only
	 * ever advances on its own when a track ends, so without this the only way
	 * past a song you did not want was to sit through it.
	 *
	 * @return true if something was next
	 */
	public static synchronized boolean skip() {
		Track next = MusicQueue.poll();
		if (next == null) {
			stop();
			return false;
		}
		// Marked as advancing before stopping, or the tick that notices the
		// silence would try to take another song out at the same time.
		advancing = true;
		advancingSince = System.currentTimeMillis();
		stop();
		MusicService.playNext(next);
		return true;
	}

	/**
	 * Back: to the start of this song, or to the one before it.
	 *
	 * <p>The five second rule is what every music player does and it is worth
	 * copying: pressing back in the middle of a song almost always means "play
	 * this again from the top", and pressing it right after one starts almost
	 * always means "I did not want that one". Guessing wrong costs a whole song.
	 */
	public static synchronized void back() {
		if (position() > 5.0) {
			seekTo(0);
			return;
		}
		Track earlier = MusicQueue.previous();
		if (earlier == null) {
			seekTo(0);
			return;
		}
		// What was on goes back to the front of the queue, so stepping back and
		// then forward lands where it started instead of losing the song.
		Track leaving = track;
		advancing = true;
		advancingSince = System.currentTimeMillis();
		stop();
		if (leaving != null) {
			MusicQueue.pushFront(leaving);
		}
		MusicService.playNext(earlier);
	}

	public static boolean canGoBack() {
		return MusicQueue.hasPrevious() || position() > 5.0;
	}

	/** Holds the track where it is, or lets it carry on. */
	public static synchronized void togglePause() {
		setPaused(!paused());
		JamPresence.speakNow();
	}

	/** Apply the room state without publishing it as a new local choice. */
	public static synchronized void setPaused(boolean paused) {
		MusicStream stream = current;
		if (stream == null) {
			return;
		}
		if (stream.paused() == paused) return;
		if (!paused) {
			stream.resume();
		} else {
			stream.pause();
		}
	}

	public static boolean paused() {
		MusicStream stream = current;
		return stream != null && stream.paused();
	}

	public static boolean isPlaying() {
		MusicStream stream = current;
		return stream != null && stream.isPlaying();
	}

	public static String error() {
		MusicStream stream = current;
		return stream == null ? null : stream.error();
	}

	public static void setVolume(float value) {
		volume = Math.max(0.0F, Math.min(1.0F, value));
		MusicStream stream = current;
		if (stream != null) {
			stream.setVolume(effectiveVolume());
		}
	}

	public static float volume() {
		return volume;
	}

	public static synchronized void stopByUser(){
        String id=track==null?"":MusicService.safeName(track.id());
        MusicService.cancel();stop();advancing=false;advancingSince=0;queueHeld=false;
        JamPresence.stoppedLocally(id);
    }
    public static synchronized void stop() {
		MusicStream stream = current;
		if (stream != null) {
			stream.stop();
			current = null;
		}
	}

	/** Seeking past the end would leave a stream decoding to nowhere. */
	private static double clampToTrack(double seconds) {
		double max = length > 0.0 ? Math.max(0.0, length - 0.5) : Double.MAX_VALUE;
		return Math.max(0.0, Math.min(max, seconds));
	}
}
