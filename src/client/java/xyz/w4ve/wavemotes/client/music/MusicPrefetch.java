package xyz.w4ve.wavemotes.client.music;

import xyz.w4ve.wavemotes.WaveMotes;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Gets the next songs ready before their turn comes.
 *
 * <p>A song nobody has added yet costs around ten seconds: yt-dlp fetches it,
 * the server converts it, and only then does it play. Paid while you are
 * choosing a song that is fine; paid <b>between two songs of a queue</b> it is
 * ten seconds of silence in the middle of a record, and it is entirely avoidable
 * because the queue says what is coming.
 *
 * <p>Two songs ahead and no more. The whole queue would mean fetching fifty
 * songs the moment somebody puts an album on, which is a lot of somebody else's
 * bandwidth for music that may never get played.
 *
 * <p>It never works while somebody is putting a song on by hand: that share of
 * the connection belongs to the thing the person is waiting for.
 */
public final class MusicPrefetch {
	private MusicPrefetch() {}

	/** How far ahead to look. Enough for the gap to be zero at normal song lengths. */
	private static final int AHEAD = 2;
	/** How often the "is it here yet" list is rebuilt off the disk. */
	private static final long CHECK_MILLIS = 1000;

	private static final AtomicBoolean WORKING = new AtomicBoolean();
    private static final AtomicBoolean CHECKING=new AtomicBoolean();
	private static volatile Set<String> ready = Set.of();
	private static volatile String working = "";
    private static final java.util.Map<String,Long> retryAfter=new java.util.concurrent.ConcurrentHashMap<>();
    private static String key(Track track){return track.id()+"|"+track.artist()+"|"+track.title();}
	private static volatile long checkedAt;

	/** True if this track is already on disk and will start the moment it is asked for. */
	public static boolean ready(String id) {
		return ready.contains(MusicService.safeName(id));
	}

	/** The track being fetched right now, or empty. */
	public static String working() {
		return working;
	}

	/**
	 * Called from the client tick. Does nothing almost every time.
	 *
	 * <p>The disk is only looked at once a second, and never from the code that
	 * draws a frame: {@code cached()} opens the file to check it really is audio,
	 * and doing that per row per frame is hundreds of reads a second for an
	 * answer that changes once a minute.
	 */
	public static void tick() {
		long now = System.currentTimeMillis();
		if (now - checkedAt < CHECK_MILLIS) {
			return;
		}
		checkedAt = now;
		List<Track> upcoming = MusicQueue.upcoming();
		if (upcoming.isEmpty()) {
			ready = Set.of();
			return;
		}
        if(!CHECKING.compareAndSet(false,true))return;
        CompletableFuture.runAsync(()->{
            try{
                Set<String> here=new HashSet<>();
                for(Track item:upcoming)if(MusicService.cached(item.id())!=null)here.add(MusicService.safeName(item.id()));
                ready=Set.copyOf(here);
                if(WORKING.get()||MusicService.busy())return;
                var current=MusicQueue.upcoming();
                for(int i=0;i<Math.min(AHEAD,current.size());i++){
                    Track next=current.get(i);
                    if(!ready.contains(MusicService.safeName(next.id()))&&System.currentTimeMillis()>=retryAfter.getOrDefault(key(next),0L)){fetch(next);return;}
                }
            }finally{CHECKING.set(false);}
        });
	}

	private static void fetch(Track track) {
		if (!WORKING.compareAndSet(false, true)) {
			return;
		}
		working = track.title();
		CompletableFuture.runAsync(() -> {
			try {
				MusicService.prepare(track);
                retryAfter.remove(key(track));
				WaveMotes.LOGGER.debug("[WaveChat] ready ahead of time: {}", track.title());
			} catch (Exception e) {
                retryAfter.put(key(track),System.currentTimeMillis()+60_000);
				// Not worth telling anyone: the song will try again on its turn, and
				// if it fails there the queue skips it with a reason.
				WaveMotes.LOGGER.debug("[WaveChat] could not get {} ready: {}",
						track.id(), e.toString());
			} finally {
				working = "";
				WORKING.set(false);
			}
		});
	}
}
