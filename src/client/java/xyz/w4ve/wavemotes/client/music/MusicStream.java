package xyz.w4ve.wavemotes.client.music;

import net.minecraft.client.sounds.JOrbisAudioStream;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;

import java.io.InputStream;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Plays a whole OGG Vorbis track, out of Minecraft's mixer.
 *
 * <p>The pipeline is the one the notification sound already used
 * ({@code JOrbisAudioStream} decoding into a {@code SourceDataLine} of
 * javax.sound), with the difference that matters for music: it is <b>streamed</b>.
 * The alert decoded two and a half seconds into memory and threw them at the
 * line in one go; a four minute track that way is tens of megabytes of PCM and a
 * frozen frame while it decodes.
 *
 * <p><b>Joining halfway is the whole point.</b> Everyone in a listening session
 * has to hear the same second at the same time, so a stream can start at any
 * offset. Vorbis has no index to jump with, so the samples before the offset are
 * decoded and dropped: decoding runs around a hundred times faster than
 * playback, so a minute in costs well under a second of waiting.
 *
 * <p>Nothing here touches Minecraft beyond the decoder, on purpose: that is what
 * lets {@code tools/MusicStreamCheck} play a real file without opening the game.
 */
public final class MusicStream implements AutoCloseable {

	/**
	 * How much audio the sound card holds.
	 *
	 * <p>This is also the head start the next track gets: a song says it is over
	 * when the decoder runs out, with this much sound still on its way to the
	 * speakers, and the next one has that long to open a file, start a decoder
	 * and begin writing. Half a second is comfortable for both.
	 *
	 * <p>It used to be a quarter, kept short so stopping felt instant. That
	 * reasoning was wrong: stopping flushes the line, which throws the buffer
	 * away whatever its size, so the length costs nothing there.
	 */
	private static final double BUFFER_SECONDS = 0.5;
	/** Samples converted per write. A quarter of the buffer keeps the line fed. */
	private static final int WRITE_SAMPLES = 4096;

	private final Thread thread;
	private final AtomicBoolean running = new AtomicBoolean(true);
	private volatile float volume;
	private volatile double startedAt;
	private volatile SourceDataLine line;
	private volatile String error;
	private volatile boolean finished;
	/** Instant the track started for everybody, or 0 when playing on our own. */
	private final long sessionEpoch;
	/** True once the needle is down and sound is actually coming out. */
	private volatile boolean needleDown;
	/** True only when the track played to its end, as opposed to being stopped. */
	private volatile boolean completed;
	/** True while the needle is held. The card keeps the position for us. */
	private volatile boolean paused;
    private final Object playback=new Object();
	/** The line's clock when this track began; its position is measured from here. */
	private volatile long baseMicros;

	private MusicStream(Callable<InputStream> source, double fromSeconds, float volume,
			long startedAtEpochMs) {
        this(source,fromSeconds,volume,startedAtEpochMs,false);
    }
    private MusicStream(Callable<InputStream> source,double fromSeconds,float volume,long startedAtEpochMs,boolean held){
        this.paused=held;
		this.volume = volume;
		this.startedAt = fromSeconds;
		this.sessionEpoch = startedAtEpochMs;
		this.thread = new Thread(() -> run(source, fromSeconds), "WaveChat-Music");
		this.thread.setDaemon(true);
		this.thread.start();
	}

	/**
	 * Starts playing in its own thread and returns straight away.
	 *
	 * @param source      opens the audio; a {@code Callable} and not a stream so the
	 *                    file is only touched on the audio thread
	 * @param fromSeconds where to drop the needle, for joining a session in progress
	 */
	public static MusicStream play(Callable<InputStream> source, double fromSeconds, float volume) {
		return new MusicStream(source, Math.max(0.0, fromSeconds), clampVolume(volume), 0L);
	}

	/**
	 * Plays a track that started at a given instant, which is how a listening
	 * session works: everybody is told the same reference and each client works
	 * out where the needle goes.
	 *
	 * <p>The offset is <b>not</b> computed here on purpose. Opening the sound card
	 * takes around half a second, and pinning the needle before that means being
	 * half a second behind everybody else for the whole track. The needle is
	 * dropped inside the audio thread, once the line is open, and it keeps chasing
	 * the clock while it skips: dropping samples runs hundreds of times faster
	 * than playing them, so it catches up in a couple of passes.
	 *
	 * @param startedAtEpochMs when the track started, on the same clock everyone uses
	 */
	public static MusicStream playPaused(Callable<InputStream> source,double position,float volume){return new MusicStream(source,Math.max(0,position),clampVolume(volume),0,true);}

    public static MusicStream playSession(Callable<InputStream> source, long startedAtEpochMs,
			float volume) {
		return new MusicStream(source, 0.0, clampVolume(volume), startedAtEpochMs);
	}

	private void run(Callable<InputStream> source, double fromSeconds) {
		try (InputStream input = source.call();
				JOrbisAudioStream decoder = new JOrbisAudioStream(input)) {
			AudioFormat format = decoder.getFormat();
			playDecoded(decoder, format, fromSeconds);
		} catch (Exception e) {
			error = e.getClass().getSimpleName() + ": " + e.getMessage();
		} finally {
			finished = true;
			running.set(false);
			closeLine();
		}
	}

	private void playDecoded(JOrbisAudioStream decoder, AudioFormat format, double fromSeconds)
			throws Exception {
		int channels = format.getChannels();
		float rate = format.getSampleRate();
		// The decoder hands over samples, not frames: a stereo frame is two of them.
		double samplesPerSecond = rate * channels;
		long[] dropTarget = {(long) (fromSeconds * samplesPerSecond)};

		int bufferBytes = (int) (rate * BUFFER_SECONDS) * format.getFrameSize();
		SourceDataLine out = acquire(format, bufferBytes);
		// **Where this track starts on the line's own clock.** A SourceDataLine
		// counts microseconds for as long as it is open and flushing does not
		// reset it, so now that the line is shared between tracks the count comes
		// in already carrying the last song: without this the second song opened
		// at 3:26, wherever the first one had got to.
		baseMicros = out.getMicrosecondPosition();
		this.line=out;
        synchronized(playback){if(!paused&&running.get())out.start();}
		if (sessionEpoch > 0L) {
			// Now, and not a moment earlier: everything above this line was latency.
			dropTarget[0] = (long) ((System.currentTimeMillis() - sessionEpoch)
					/ 1000.0 * samplesPerSecond);
		}

		byte[] pcm = new byte[WRITE_SAMPLES * 2];
		int[] filled = {0};
		long[] dropped = {0};
		// The consumer runs inside the decoder, so writing to the line from here is
		// what paces the whole thing: write() blocks when the card is full, and that
		// block IS the clock. No sleeps anywhere.
		it.unimi.dsi.fastutil.floats.FloatConsumer consumer = sample -> {
			if (!running.get()) {
				return;
			}
			if (dropped[0] < dropTarget[0]) {
				dropped[0]++;
				// While catching up with a session, the target moves: the clock does not
				// stop for us. Re-reading it every few thousand samples costs nothing and
				// is what lands the needle on the same second as everybody else.
				if (sessionEpoch > 0L && (dropped[0] & 0xFFF) == 0) {
					dropTarget[0] = (long) ((System.currentTimeMillis() - sessionEpoch)
							/ 1000.0 * samplesPerSecond);
				}
				return;
			}
			if (!needleDown) {
				if (dropped[0] > 0) {
					startedAt = dropped[0] / samplesPerSecond;
				}
				needleDown = true;
			}
			int value = Math.round(sample * volume * Short.MAX_VALUE);
			value = Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, value));
			pcm[filled[0]++] = (byte) value;
			pcm[filled[0]++] = (byte) (value >>> 8);
			if (filled[0] == pcm.length) {
				writeFully(out,pcm,filled[0]);
				filled[0] = 0;
			}
		};

		while (running.get() && decoder.readChunk(consumer)) {
			// readChunk returns false at the end of the file.
		}
		if (running.get()) {
			if (filled[0] > 0) {
				writeFully(out,pcm,filled[0]);
			}
			// **No drain, on purpose.** Draining waits for the card to play out its
			// last quarter second and only then says the track is over, so the next
			// one starts from an empty buffer and there is a hole between them.
			// Records are made with songs that run into each other, and a hole is
			// exactly what ruins them.
			//
			// Saying "over" while that quarter second is still playing is what
			// gives the next track its head start: it writes in behind what is
			// still coming out, on a line that never stops.
			completed = true;
		}
	}

	/**
	 * Seconds of track heard so far, counting where it was joined.
	 *
	 * <p>While the needle is still coming down (opening the card, skipping to the
	 * offset) it answers where the track <b>should</b> be, not zero. Otherwise the
	 * progress bar would drop to the start for a third of a second on every seek,
	 * which looks like a bug even though the sound is fine.
	 */
    private void writeFully(SourceDataLine out,byte[] pcm,int count){
        int offset=0;
        while(offset<count&&running.get()){
            synchronized(playback){
                while(paused&&running.get())try{playback.wait();}catch(InterruptedException e){Thread.currentThread().interrupt();return;}
            }
            if(!running.get())return;
            int written=out.write(pcm,offset,count-offset);
            if(written>0)offset+=written;
            else try{Thread.sleep(2);}catch(InterruptedException e){Thread.currentThread().interrupt();return;}
        }
    }

	public double positionSeconds() {
		SourceDataLine current = line;
		if (!needleDown || current == null) {
			return sessionEpoch > 0L
					? (System.currentTimeMillis() - sessionEpoch) / 1000.0 : startedAt;
		}
		return startedAt + (current.getMicrosecondPosition() - baseMicros) / 1_000_000.0;
	}

	public void setVolume(float value) {
		this.volume = clampVolume(value);
	}

	public float volume() {
		return volume;
	}

	/**
	 * True once sound is really coming out, as opposed to still opening the card
	 * or skipping to the offset. It is what a "buffering" indicator would read,
	 * and what the harness times: the logical position moves before this does.
	 */
	public boolean isSounding() {
		return needleDown && running.get() && !paused;
	}

	/** True while there is still audio to come out. */
	public boolean isPlaying() {
		return running.get() && !finished;
	}

	/** True if it played to the end. Stopping it does not count. */
	public boolean completed() {
		return completed;
	}

	/** What went wrong, or null. Worth showing: a track that never sounds is a bug report. */
	public String error() {
		return error;
	}

	/** Stops now. The buffered quarter second is dropped, not played out. */
	public void stop() {
		running.set(false);
        synchronized(playback){playback.notifyAll();}
		if (completed) {
			// Ended on its own and the next track is taking over: the line keeps
			// running and whatever is still in it is the end of this song.
			handOver();
			return;
		}
		// Started again before closing: a paused line has a full buffer, and the
		// audio thread is parked inside write() waiting for room. Closing under it
		// would leave that thread stuck on a line that no longer exists.
		SourceDataLine open = line;
		if (open != null && paused) {
			paused = false;
			open.start();
		}
		closeLine();
	}

	/**
	 * Holds the needle where it is.
	 *
	 * <p>Stopping the line is the whole implementation, and it is also what makes
	 * the position behave: the clock here is the card's own
	 * {@code getMicrosecondPosition}, which does not advance while the line is
	 * stopped. So a pause freezes the progress bar for free, with nothing to
	 * remember and nothing to add back on resume.
	 *
	 * <p>The audio thread parks inside {@code write()} once the buffer fills,
	 * which is exactly where it should wait: no polling, no flag to check in the
	 * inner loop.
	 */
    public void pause(){
        synchronized(playback){if(paused||!running.get())return;paused=true;SourceDataLine open=line;if(open!=null)open.stop();}
    }
    public void resume(){
        synchronized(playback){if(!paused)return;paused=false;SourceDataLine open=line;if(open!=null&&running.get())open.start();playback.notifyAll();}
    }

	public boolean paused() {
		return paused;
	}

	@Override
	public void close() {
		stop();
	}

	/** Waits for the end. Only the harness needs this; the game never blocks. */
	public void await(long millis) throws InterruptedException {
		thread.join(millis);
	}

	/**
	 * A line to play through, kept open between tracks.
	 *
	 * <p><b>Measured</b>: asking the mixer for a line and opening it costs around
	 * 60 ms every time, and the very first one half a second. Paid once that is
	 * nothing; paid between two songs of an album it is the little gap you can
	 * hear, on top of starting a decoder. So the line is not closed when a track
	 * ends: it is flushed and handed to the next one, which is the same thing a
	 * record player does by not lifting the arm off between sides.
	 *
	 * <p>Only reused when the format matches, which in practice is always: every
	 * track goes through the same conversion. If it does not, or if the line is
	 * somehow still in use, a fresh one is opened and this one is left alone.
	 */
	private static SourceDataLine shared;
	private static AudioFormat sharedFormat;
	private static boolean sharedBusy;
	/** True when the line was passed on by a track that ended, not stopped. */
	private static boolean handedOver;
	private static final Object LINES = new Object();

	private SourceDataLine acquire(AudioFormat format, int bufferBytes) throws Exception {
		synchronized (LINES) {
			if (shared != null && !sharedBusy && format.matches(sharedFormat)) {
				sharedBusy = true;
				usingShared = true;
				// NOT flushed when the last track handed over: what is in there is
				// its final quarter second, still on its way out of the speakers,
				// and throwing it away would put a hole exactly where a record
				// wants none. Flushed only after a stop, where the leftovers belong
				// to something somebody chose to end.
				if (!handedOver) {
					shared.flush();
				}
				handedOver = false;
				return shared;
			}
			SourceDataLine out = AudioSystem.getSourceDataLine(format);
			out.open(format, bufferBytes);
			if (shared == null) {
				shared = out;
				sharedFormat = format;
				sharedBusy = true;
				usingShared = true;
			} else {
				// Someone else has the shared one. This track gets its own, and
				// closes it properly when it ends.
				usingShared = false;
			}
			return out;
		}
	}

	/** True once sound is actually coming out, which is what a gap is measured to. */
	public boolean needleDown() {
		return needleDown;
	}

	public boolean finished() {
		return finished;
	}

	/** True when this stream is playing through the line everybody shares. */
	private volatile boolean usingShared;

	/** Lets go of the shared line without touching what is still playing on it. */
	private void handOver() {
		if (line == null) {
			return;
		}
		line = null;
		synchronized (LINES) {
			if (usingShared) {
				sharedBusy = false;
				handedOver = true;
			}
		}
	}

	private void closeLine() {
		if (completed) {
			handOver();
			return;
		}
		SourceDataLine current = line;
		if (current == null) {
			return;
		}
		line = null;
		synchronized (LINES) {
			if (usingShared && current == shared) {
				try {
					// Stopped and emptied, NOT closed: the next track finds it ready
					// and starts without the mixer being asked for anything.
					current.stop();
					current.flush();
				} catch (Exception ignored) {
					// A line the mixer took away is not worth a log line; the next
					// track will simply open a new one.
					shared = null;
					sharedFormat = null;
				}
				sharedBusy = false;
				return;
			}
		}
		try {
			current.stop();
			current.close();
		} catch (Exception ignored) {
			// Closing a line that the mixer already took away is not worth a log line.
		}
	}

	private static float clampVolume(float value) {
		return Math.max(0.0F, Math.min(1.0F, value));
	}
}
