package xyz.w4ve.wavemotes.client.music;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.WaveChatPaths;
import xyz.w4ve.wavemotes.client.WaveHttp;
import xyz.w4ve.wavemotes.client.WaveMotesConfig;

import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Turns a link into something the game can play.
 *
 * <p>Two steps, and the split is the point. The server prepares the track once
 * (downloads it, converts it to the OGG Vorbis that Minecraft understands) and
 * serves it as a plain file; every client then <b>downloads it to disk</b> and
 * plays from there. Streaming straight off the network would have been less
 * code and would have thrown away what makes this worth having: with the file
 * local, moving the needle costs a few hundred milliseconds instead of a new
 * download, and a track that is already cached starts instantly.
 *
 * <p>Identity is proved the same way as uploading an image: the mod joins the
 * Mojang session servers with a random {@code serverId} and the backend asks
 * Mojang who joined with it. No token that can leak, and the server will not
 * download anything for somebody who is not on the whitelist.
 */
public final class MusicService {
	private MusicService() {}

	private static final java.util.concurrent.atomic.AtomicLong BUSY = new java.util.concurrent.atomic.AtomicLong();
    private static final java.util.concurrent.atomic.AtomicLong PREPARES = new java.util.concurrent.atomic.AtomicLong();
    private static volatile Process inFlightProcess;
    private static volatile boolean manualSelection;

	/**
	 * Which request is the one that counts.
	 *
	 * <p>Clicking a song you did not mean to and then clicking the right one used
	 * to do nothing until the wrong one had finished downloading: the second
	 * press was refused because the first was still going. That is backwards. The
	 * newest thing a person asked for is by definition the one they want, so a
	 * new request takes over and the old one is told to stop and to keep quiet
	 * about it.
	 *
	 * <p>Every step of a fetch checks the number it started with. If it has moved
	 * on, that fetch drops what it was doing rather than dropping a needle on
	 * somebody who has already chosen something else.
	 */
	private static final java.util.concurrent.atomic.AtomicLong REQUEST =
			new java.util.concurrent.atomic.AtomicLong();
	/** The download in flight, so a new request can stop it mid-file. */
	private static volatile StreamingDownload inFlight;
	private static final java.util.Map<String, Track> albumTracks = java.util.Collections.synchronizedMap(
			new java.util.LinkedHashMap<String, Track>(32, 0.75F, true) {
				@Override protected boolean removeEldestEntry(java.util.Map.Entry<String, Track> entry) {
					return size() > 256;
				}
			});

	/** Claims the player's attention: everything older is now stale. */
	private static long claim(){return claim(true);}
    private static synchronized long claim(boolean manual) {
        manualSelection=manual;
        if(manual)JamPresence.cancelFollowing();
		long mine = REQUEST.incrementAndGet();
        BUSY.set(mine);
		Process process=inFlightProcess;inFlightProcess=null;
        if(process!=null && process.isAlive())process.destroyForcibly();
        StreamingDownload old = inFlight;
		if (old != null) {
			// Half a file of something nobody wants any more.
			old.close();
			inFlight = null;
		}
		return mine;
	}

	/** True while this request is still the newest one asked for. */
	static boolean current(long mine) {
		return mine==0 || (mine<0 ? BUSY.get()==mine : REQUEST.get()==mine);
	}

	/** Where the downloaded tracks live. Same idea as the image cache. */
	public static synchronized void cancel(){
        REQUEST.incrementAndGet();BUSY.set(0);
        StreamingDownload live=inFlight;inFlight=null;if(live!=null)live.close();
        Process process=inFlightProcess;inFlightProcess=null;if(process!=null&&process.isAlive())process.destroyForcibly();
        JamPresence.cancelFollowing();
    }
    static long claimJoin(){return claim(false);}
    static long claimManualJoin(){return claim();}
    static void finishJoin(long ticket){finishRequest(ticket);}
    public static boolean selecting(){return BUSY.get()>0&&manualSelection;}
    private static void finishRequest(long ticket){BUSY.compareAndSet(ticket,0);}
    private static synchronized void registerFlight(StreamingDownload live,long ticket,Process process){
        if(!current(ticket)){live.close();if(process!=null)process.destroyForcibly();throw new java.util.concurrent.CancellationException();}
        if(ticket!=0){inFlight=live;inFlightProcess=process;}
    }
    public static Path cacheDir() {
		return WaveChatPaths.root().resolve("music");
	}

	public static boolean busy() {
		return BUSY.get()!=0;
	}

	/**
	 * Prepares a link and plays it, reporting progress in plain words.
	 *
	 * @param onDone given the track when it starts playing, or null on failure
	 */
	public static void playLink(String link, Consumer<Component> status, Consumer<Track> onDone) {
		String url = link == null ? "" : link.trim();
		if (url.isEmpty()) {
			return;
		}
		// A name is as good as a link: the server searches for anything that is not
		// a URL, which is how a music bot is used and how it was asked for.
		if (url.length() < 2) {
			status.accept(Component.translatable("wavechat.music.not_a_link"));
			return;
		}
		long mine = claim();

		status.accept(Component.translatable("wavechat.music.preparing"));
		CompletableFuture.runAsync(() -> {
            boolean scheduled=false;
			try {
				Track track = lookUp(url, status);
				if (!current(mine)) {
					return;
				}
				if (track == null) {
					status.accept(Component.translatable("wavechat.music.no_results"));
					Minecraft.getInstance().execute(() -> {if(current(mine)&&onDone!=null)onDone.accept(null);});
					return;
				}
				Audio audio = obtain(track, url, status, mine);
				if (!current(mine)) {
					return;
				}
				play(track, audio, onDone, mine);scheduled=true;
			} catch (Exception e) {
                if(!current(mine))return;
				WaveMotes.LOGGER.warn("[WaveChat] could not prepare {}: {}", url, e.toString());
				status.accept(xyz.w4ve.wavemotes.client.WaveOops.about("PLAY", e));
				Minecraft.getInstance().execute(() -> {if(current(mine)&&onDone!=null)onDone.accept(null);});
			} finally {
				if(!scheduled)finishRequest(mine);
			}
		});
	}

	/**
	 * Plays one particular result, once somebody has chosen it from the list.
	 *
	 * <p>Same path as {@link #playLink}, minus the searching: the choice has
	 * already been made, and searching again could land on something else.
	 */
	public static void playTrack(Track track, Consumer<Component> status, Consumer<Track> onDone) {
		if (track == null) {
			return;
		}
		long mine = claim();

		CompletableFuture.runAsync(() -> {
            boolean scheduled=false;
			try {
				// A song picked out of a record has a name and no id, because
				// MusicBrainz and Spotify describe music rather than host it. It
				// gets looked up here, the same as one reaching its turn in the
				// queue: without this, clicking a track inside an album asked
				// YouTube for the video with no id at all.
				Track ready = resolveByName(track);
				if (!current(mine)) {
					return;
				}
				if (ready != track) {
					status.accept(Component.translatable("wavechat.music.preparing"));
				}
				Audio audio = obtain(ready, "https://www.youtube.com/watch?v="
						+ safeName(ready.id()), status, mine);
				if (!current(mine)) {
					return;
				}
				play(ready, audio, onDone, mine);scheduled=true;
			} catch (Exception e) {
                if(!current(mine))return;
				WaveMotes.LOGGER.warn("[WaveChat] could not play {}: {}",
						track.id().isEmpty() ? track.title() : track.id(), e.toString());
				status.accept(xyz.w4ve.wavemotes.client.WaveOops.about("PLAY", e));
				Minecraft.getInstance().execute(() -> {if(current(mine)&&onDone!=null)onDone.accept(null);});
			} finally {
				if(!scheduled)finishRequest(mine);
			}
		});
	}

	/**
	 * Gets a track onto the disk without playing it.
	 *
	 * <p>This is what makes a queue feel like a queue: the ten seconds a new song
	 * costs are paid while the previous one is still playing, so the change is
	 * instant. Returns quietly if somebody is putting music on right now, because
	 * that download is the one being waited for.
	 */
	public static void prepare(Track track) throws Exception {
		if (track == null || cached(track.id()) != null) {
			return;
		}
		long ticket=-PREPARES.incrementAndGet();
        if(!BUSY.compareAndSet(0,ticket))return;
		try {
			Track ready = resolveByName(track);
            if(!current(ticket))return;
			MusicQueue.resolved(track, ready);
			Audio audio = obtain(ready, "https://www.youtube.com/watch?v="
					+ safeName(ready.id()), message -> { },ticket);
			// Waited out on purpose: half a file in the cache is not a track that
			// is ready, and being ready is the entire point of doing this early.
			if (audio.live() != null) {
				awaitComplete(audio.live());
			}
		} finally {
			finishRequest(ticket);
		}
	}

	/**
	 * Starts the next track of the queue, when one finishes on its own.
	 *
	 * <p>Album entries are resolved by name before fetching. A preparation failure
	 * puts the selected entry back and holds the queue; repeated network errors
	 * must not silently discard every remaining song. The music screen carries
	 * a small grey retry hint, with the detailed error kept in the log.
	 */
    static void playNext(Track track) {
        long mine=claim();
        CompletableFuture.runAsync(()->{
            boolean[] scheduled={false};
            try{
                QueueAdvance.run(track,MusicService::resolveByName,
                    ready->obtain(ready,"https://www.youtube.com/watch?v="+safeName(ready.id()),message->{},mine),
                    (ready,audio)->{play(ready,audio,played->{},mine);scheduled[0]=true;},
                    ()->current(mine),retry->Minecraft.getInstance().execute(()->{
                        if(current(mine)){MusicQueue.pushFront(retry);MusicPlayer.queueFailed();}
                    }),error->WaveMotes.LOGGER.warn("[WaveChat] queue held at {}: {}",track.title(),error.toString()));
            }finally{if(!scheduled[0])finishRequest(mine);}
        });
    }

	/**
	 * Audio ready to play: how to open it, and the download still filling it in.
	 *
	 * <p>The download is kept because a song being played is not the same thing
	 * as a song that has finished arriving: the needle can already be down while
	 * the last megabytes land.
	 */
	record Audio(java.util.concurrent.Callable<InputStream> source, StreamingDownload live,
			Path onDisk) {

		Audio(java.util.concurrent.Callable<InputStream> source, StreamingDownload live) {
			this(source, live, null);
		}

		static Audio of(Path file) {
			return new Audio(() -> Files.newInputStream(file), null, file);
		}

		/**
		 * The file, once it is all here. Null while it is still arriving.
		 *
		 * <p>A track that was already cached is finished by definition, and saying
		 * otherwise is what left album songs with no length: they arrive from the
		 * record with none of their own, the length is meant to be read off the
		 * file, and this answered "not yet" for a file that was sitting there.
		 */
		Path finished() {
			if (live == null) {
				return onDisk;
			}
			return live.complete() ? live.file() : null;
		}
	}

	/**
	 * Drops the needle.
	 *
	 * <p>The length comes from the search when there is one, and is only read off
	 * the file when there is not: reading it means seeking to the last page of
	 * the Ogg, which cannot be done on a file that is still being written. If it
	 * has to be read, the download is waited out first.
	 */
	/**
	 * A song that is only a name, turned into one that can be played.
	 *
	 * <p>A track queued from a Spotify link has no id, because a Spotify id is of
	 * no use for playing anything. Looking it up <b>when its turn comes</b> and
	 * not when the record was added is the difference between a first note in two
	 * seconds and a minute of searching thirteen times before anything happens.
	 */
	private static Track resolveByName(Track track) throws Exception {
		if (track.id() != null && !track.id().isEmpty()) {
			// A track whose title IS its id has no name at all: it came from an
			// invitation, which only carries an id, and nobody wants to be told
			// they are listening to "H1M3boFfeng". The name is looked up once and
			// the id stays exactly as it was, so this cannot change what plays.
			if (track.id().equals(track.title())) {
				return withName(track);
			}
			return track;
		}
		String query = track.artist() == null || track.artist().isBlank()
				? track.title() : track.title() + " " + track.artist();
		String key = track.title() + "\u0000" + track.artist();
		Track cachedResolution = albumTracks.get(key);
		if (cachedResolution != null) return cachedResolution;
		// The same order as the screen: the song, and only then whatever else
		// answers to those words.
		List<Track> found = List.of();
		try {
			found = YouTubeSearch.songs(query, 1);
		} catch (Exception ignored) {
			// YouTube Music is the better answer, not the only one.
		}
		if (found.isEmpty()) {
			found = YouTubeSearch.search(query, 1);
		}
		if (found.isEmpty() && LocalFetch.available()) {
			Track one = LocalFetch.search(query);
			if (one != null) {
				found = List.of(one);
			}
		}
		if (found.isEmpty()) {
			throw new NotOnServer("no encontre " + track.title());
		}
		// The name from Spotify is kept over the one from YouTube: it is the
		// reason somebody pasted the link instead of typing the words.
		Track hit = found.get(0);
		Track resolved = new Track(hit.id(), track.title(), track.artist(), hit.artUrl(),
				track.seconds() > 0 ? track.seconds() : hit.seconds());
		albumTracks.put(key, resolved);
		return resolved;
	}

	/** How many results to look through for the one whose id is ours. */
	private static final int NAME_LOOKUP_RESULTS = 10;

	/**
	 * The same track with a real name on it, or unchanged if none can be had.
	 *
	 * <p><b>Only a track that has no name is looked up</b>, and the answer is
	 * only taken if it is the same video. It used to search YouTube Music for the
	 * bare id as if it were words and take the first song: for {@code dC-yOpsiY4A}
	 * ("Re-Education (Through Labor)") that is "Thunderstruck" by AC/DC, because
	 * "dC" reads as AC/DC. It also overwrote the good title the jam had sent. Even
	 * the search by the video's own URL does not put it first (8-dec-2026: a Hot
	 * Wheels video came before it), hence matching by id and never by position.
	 */
	public static Track withName(Track track) {
		String id = safeName(track.id());
		if (id.isEmpty() || track.local() || hasName(track)) {
			return track;
		}
		try {
			for (Track hit : YouTubeSearch.search("https://www.youtube.com/watch?v=" + id,
					NAME_LOOKUP_RESULTS)) {
				if (id.equals(safeName(hit.id())) && hasName(hit)) {
					return new Track(track.id(), hit.title(), hit.artist(),
							track.artUrl(), track.seconds() > 0 ? track.seconds() : hit.seconds());
				}
			}
		} catch (Exception e) {
			WaveMotes.LOGGER.debug("[WaveChat] could not name {}: {}",
					track.id(), e.toString());
		}
		return track;
	}

	/** A title that is a real name: not empty, and not just the id again. */
	static boolean hasName(Track track) {
		String title = track.title();
		return title != null && !title.isBlank()
				&& !title.equals(track.id()) && !title.equals(safeName(track.id()));
	}

	private static void play(Track track, Audio audio, Consumer<Track> onDone) throws Exception {
		play(track, audio, onDone, 0);
	}

	private static void play(Track track, Audio audio, Consumer<Track> onDone, long request) throws Exception {
		double seconds = track.seconds();
		if (seconds <= 0) {
			Path file = audio.finished();
			if (file == null && audio.live() != null) {
				file = awaitComplete(audio.live());
			}
			seconds = file == null ? 0 : OggDuration.of(file);
		}
		double length = seconds;
		Track playing = new Track(track.id(), track.title(), track.artist(),
				track.artUrl(), length);
        Minecraft.getInstance().execute(()->{
            try{
                if(request!=0&&!current(request))return;
                MusicPlayer.start(audio.source(),System.currentTimeMillis(),length,playing);
                if(onDone!=null)onDone.accept(playing);
            }finally{if(request!=0)finishRequest(request);}
        });
	}

	/** Waits for a download to land, and hands back the file it left. */
	private static Path awaitComplete(StreamingDownload live) throws Exception {
		while (!live.complete()) {
			if (live.failure() != null) {
				throw live.failure();
			}
			Thread.sleep(50);
		}
		return live.file();
	}

	/**
	 * Finds the song: on this machine if it can, on the server if it cannot.
	 *
	 * <p>Searching happens here and not on the server because YouTube turns the
	 * server away. Somebody without yt-dlp can still play anything already added,
	 * which is what {@code /music/find} is for.
	 */
	private static Track lookUp(String query, Consumer<Component> status) throws Exception {
		if (LocalFetch.available()) {
			return LocalFetch.search(query);
		}
		// A link already says which song it is. Without yt-dlp it still cannot be
		// brought in, but if somebody else added it the id is all that is needed.
		String id = videoId(query);
		if (id != null) {
			return new Track(id, id, "", null, 0);
		}
		if (!xyz.w4ve.wavemotes.client.hub.Hubs.musicCache()) {
			throw new NotOnServer(Component.translatable("wavechat.music.fetch_yourself").getString());
		}
		status.accept(Component.translatable("wavechat.music.searching_server"));
		List<Track> found = searchServer(query, 1);
		return found.isEmpty() ? null : found.get(0);
	}

	/** The video id inside a YouTube link, or null if there is not one. */
	public static String videoId(String text) {
		String clean = text == null ? "" : text.trim();
		if (!clean.startsWith("http")) {
			return null;
		}
		java.util.regex.Matcher matcher = VIDEO_ID.matcher(clean);
		return matcher.find() ? matcher.group(1) : null;
	}

	private static final java.util.regex.Pattern VIDEO_ID = java.util.regex.Pattern.compile(
			"(?:v=|youtu\\.be/|/shorts/|/embed/)([A-Za-z0-9_-]{6,20})");

	/** Gets the audio: from the server if it is there, from here if it is not. */
	private static Audio obtain(Track track, String query, Consumer<Component> status)
			throws Exception {
		return obtain(track, query, status, 0);
	}

	/**
	 * @param mine the request this belongs to, or 0 when nobody is waiting on it
	 */
	private static Audio obtain(Track track, String query, Consumer<Component> status, long mine)
			throws Exception {
		if(!current(mine))throw new java.util.concurrent.CancellationException();
        Path cached = cached(track.id());
		// A server that only runs jams keeps no songs: nothing is asked of it and
		// nothing is sent to it, and this computer fetches and converts on its own.
		boolean kept = xyz.w4ve.wavemotes.client.hub.Hubs.musicCache();
		if (cached != null) {
			// **Shared even though it is already here.** Playing from the cache
			// used to skip sharing altogether, so a song you had from yesterday
			// was one nobody else could ever join: they got a 404, fell back to
			// fetching it themselves, and whoever's connection YouTube did not
			// like got "confirm you are not a bot" in the middle of the chat.
			if(!track.local()&&kept)shareIfMissing(track,cached);
			return Audio.of(cached);
		}
		if (!kept) {
			if (!LocalFetch.available()) {
				throw new NotOnServer(Component.translatable("wavechat.music.fetch_yourself").getString());
			}
			if (!LocalFetch.canConvert()) {
				throw new NotOnServer(Component.translatable("wavechat.music.needs_ffmpeg").getString());
			}
		} else try {
			status.accept(Component.translatable("wavechat.music.downloading", track.title()));
			return stream(track, false,mine);
		} catch (Exception notThereYet) {
            if(!current(mine))throw new java.util.concurrent.CancellationException();
			if (!LocalFetch.available()) {
				// Nobody has added this one and this computer cannot go and get
				// it. Saying "HTTP 404" here would be telling the truth in the
				// one language that helps nobody.
				throw notThereYet instanceof NotOnServer
						? new NotOnServer(Component.translatable(
								"wavechat.music.not_added_yet").getString())
						: notThereYet;
			}
		}
		// Nobody has added it: this machine fetches it and hands it to the server,
		// so the next person to ask for it gets it straight away.
		if (mine != 0 && !current(mine)) {
			// Somebody has already asked for something else: the four seconds this
			// takes belong to that, not to a song nobody is waiting for now.
			throw new NotOnServer("cancelled");
		}
		status.accept(Component.translatable("wavechat.music.fetching", track.title()));
		Path raw;
		try {
			raw = LocalFetch.fetch(query, safeName(track.id()), cacheDir());
		} catch (Exception turnedAway) {
			// YouTube will not serve this computer. Somebody else on the server
			// almost certainly can, so the request is left with them and the
			// server is asked again for a while: it turns up when they fetch it.
			if (!kept || turnedAway.getMessage() == null
					|| !turnedAway.getMessage().contains("YouTube is not answering")) {
				throw turnedAway;
			}
			FetchRelay.ask(track, query);
			status.accept(Component.translatable("wavechat.music.asking_around"));
			for (int wait = 0; wait < RELAY_TRIES; wait++) {
				Thread.sleep(RELAY_WAIT_MILLIS);
				if (mine != 0 && !current(mine)) {
					throw new NotOnServer("cancelled");
				}
				try {
					return stream(track, true,mine);
				} catch (NotOnServer notYet) {
					// Still nobody has picked it up.
				}
			}
			throw turnedAway;
		}

		if (LocalFetch.canConvert()) {
			// **The file is already here.** Sending three megabytes up, waiting for
			// the server to convert them and pulling six back down to get audio we
			// are holding is around five seconds of waiting for nothing. So it is
			// converted here and played at once, and the server gets its copy in
			// the background, for everybody else.
			status.accept(Component.translatable("wavechat.music.converting"));
			Path here = cacheDir().resolve(safeName(track.id()) + ".ogg");
			try {
				// Played WHILE it converts, the same as one arriving over the
				// network: waiting four seconds for an encode to finish when the
				// first second of music was ready almost at once is four seconds
				// of nothing happening.
				Process ffmpeg = LocalFetch.convertStreaming(raw);
				StreamingDownload live = StreamingDownload.start(ffmpeg::getInputStream, here);
				registerFlight(live,mine,ffmpeg);
				try {
					live.awaitStart();
				} catch (Exception e) {
					live.close();
					ffmpeg.destroyForcibly();
					throw e;
				}
				// Shared with the length worked out from the file, not with the one
				// the track arrived with: a song taken off a record comes with a
				// name and often nothing else, and the server used to turn every
				// one of those away. Nobody was sharing anything, and pressing an
				// invitation answered "HTTP 404" for a song being listened to.
				if (kept) {
					shareLater(track, raw, live);
				} else {
					// Nobody to hand it to: the download goes once ffmpeg has read it
					// (deleting it while open is refused on Windows).
					ffmpeg.onExit().thenRun(() -> {
						try {
							Files.deleteIfExists(raw);
							Files.deleteIfExists(raw.resolveSibling(safeName(track.id()) + ".webp"));
						} catch (Exception ignored) {
							// A leftover download is not worth reporting.
						}
					});
				}
				prune();
				return new Audio(live::open, live);
			} catch (Exception cannot) {
                if(!current(mine))throw new java.util.concurrent.CancellationException();
				if (!kept) throw cannot;
				// Whatever went wrong locally, the long way round still works.
				WaveMotes.LOGGER.debug("[WaveChat] converting here did not work ({}); "
						+ "letting the server do it", cannot.toString());
			}
		}

		status.accept(Component.translatable("wavechat.music.sharing"));
		try {
			upload(track, raw);
		} finally {
			// The raw file was only ever a parcel for the server: what plays is the
			// converted one, and leaving this around would fill the disk twice over.
			Files.deleteIfExists(raw);
			Path picture = raw.resolveSibling(safeName(track.id()) + ".webp");
			Files.deleteIfExists(picture);
		}
		// Now it exists over there, converted into something Minecraft can play,
		// and it is asked for WITHOUT going through any cache. Seconds ago the
		// answer to this same address was "404", and Cloudflare kept that answer
		// for four hours: the song sat on the server, complete, while everybody
		// who asked for it was told it did not exist. The server no longer lets
		// a 404 be cached, and this is the belt to that pair of braces, because
		// the caches in between belong to nobody we can fix.
		return stream(track, true);
	}

	/**
	 * Hands the track to the server without anybody waiting for it.
	 *
	 * <p>The person who added it is already listening; this is for whoever asks
	 * for it next. If it fails, the song simply is not on the server yet and the
	 * next person to want it fetches it themselves, which is what would have
	 * happened anyway.
	 */
	/**
	 * Hands over a song we already had, if the server does not have it.
	 *
	 * <p>Quiet and in the background: whoever is listening does not care, and the
	 * point is the next person. Asking first costs one small request and avoids
	 * sending six megabytes for nothing.
	 */
	public static void shareCached(Track track, Path file) {
		SHARED.remove(safeName(track.id()));
		shareIfMissing(track, file);
	}

	private static void shareIfMissing(Track track, Path file) {
		if (!xyz.w4ve.wavemotes.client.hub.Hubs.musicCache()) {
			return;
		}
		if (!SHARED.add(safeName(track.id()))) {
			// Asked about this one already this session.
			return;
		}
		CompletableFuture.runAsync(() -> {
			try {
				HttpRequest ask = HttpRequest.newBuilder(URI.create(
								files() + safeName(track.id()) + ".ogg"))
						.header("User-Agent", "WaveChat/" + WaveMotes.MOD_ID)
						.timeout(Duration.ofSeconds(20))
						.method("HEAD", HttpRequest.BodyPublishers.noBody()).build();
				HttpResponse<Void> answer = WaveHttp.send(
						ask, HttpResponse.BodyHandlers.discarding());
				if (answer.statusCode() == 200) {
					return;
				}
				Track full = track.seconds() > 0 ? track
						: new Track(track.id(), track.title(), track.artist(),
								track.artUrl(), OggDuration.of(file));
				upload(full, file);
				WaveMotes.LOGGER.info("[WaveChat] shared {} with the server so others "
						+ "can join it", full.title());
			} catch (Exception e) {
				SHARED.remove(safeName(track.id()));
				WaveMotes.LOGGER.debug("[WaveChat] could not share {}: {}",
						track.id(), e.toString());
			}
		});
	}

	/** Tracks already offered to the server this session, to ask once each. */
	private static final java.util.Set<String> SHARED =
			java.util.concurrent.ConcurrentHashMap.newKeySet();

	private static void shareLater(Track track, Path raw, StreamingDownload live) {
		CompletableFuture.runAsync(() -> {
			try {
				// **Handed over at once, without waiting for anything.** This used
				// to wait for the local conversion to finish just to work out the
				// length, and every second of that is a second the others cannot
				// start: they ask the server, it does not have it yet, and they
				// wait. The server has ffmpeg and measures the length itself, so
				// there is nothing left to wait for.
				upload(track, raw);
			} catch (Exception e) {
				WaveMotes.LOGGER.debug("[WaveChat] could not share {}: {}",
						track.id(), e.toString());
			} finally {
				try {
					Files.deleteIfExists(raw);
					Files.deleteIfExists(raw.resolveSibling(safeName(track.id()) + ".webp"));
				} catch (Exception ignored) {
					// A leftover parcel is not worth reporting.
				}
			}
		});
	}

	/** Songs already on the server, searched by title. */
	public static List<Track> searchServer(String query, int limit) throws Exception {
		HttpRequest request = HttpRequest.newBuilder(URI.create(base() + "find?q="
						+ encode(query)))
				.header("User-Agent", "WaveChat/" + WaveMotes.MOD_ID)
				.timeout(Duration.ofSeconds(20)).GET().build();
		HttpResponse<String> response = WaveHttp.send(
				request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		if (response.statusCode() != 200) {
			throw new IllegalStateException("HTTP " + response.statusCode());
		}
		var tracks = JsonParser.parseString(response.body()).getAsJsonObject()
				.getAsJsonArray("tracks");
		List<Track> found = new java.util.ArrayList<>();
		for (var element : tracks) {
			JsonObject entry = element.getAsJsonObject();
			String art = entry.has("art") ? entry.get("art").getAsString() : "";
			found.add(new Track(entry.get("id").getAsString(),
					entry.get("title").getAsString(),
					entry.has("artist") ? entry.get("artist").getAsString() : "",
					art.isEmpty() ? null : files() + art,
					entry.has("seconds") ? entry.get("seconds").getAsDouble() : 0.0));
			if (found.size() >= limit) {
				break;
			}
		}
		return found;
	}

	/** Hands a freshly fetched track to the server so everybody else can hear it. */
	private static void upload(Track track, Path file) throws Exception {
		Minecraft mc = Minecraft.getInstance();
		var user = mc.getUser();
		String serverId=xyz.w4ve.wavemotes.client.upload.Proof.mojangServerId();
		mc.getMinecraftSessionService().joinServer(
				user.getProfileId(), user.getAccessToken(), serverId);
		String boundary = "wavechat" + System.nanoTime();
		var body = new java.io.ByteArrayOutputStream();
		field(body, boundary, "username", user.getName());
		field(body, boundary, "serverId", serverId);
		field(body, boundary, "id", safeName(track.id()));
		field(body, boundary, "title", track.title());
		field(body, boundary, "artist", track.artist());
		field(body, boundary, "seconds", String.valueOf(track.seconds()));
		filePart(body, boundary, "track", file.getFileName().toString(),
				"application/octet-stream", Files.readAllBytes(file));
		Path art = LocalFetch.artOf(file, safeName(track.id()));
		if (art != null) {
			filePart(body, boundary, "art", art.getFileName().toString(),
					"application/octet-stream", Files.readAllBytes(art));
		}
		body.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
		HttpRequest request = HttpRequest.newBuilder(URI.create(base() + "upload"))
				.header("Content-Type", "multipart/form-data; boundary=" + boundary)
				.header("User-Agent", "WaveChat/" + WaveMotes.MOD_ID)
				.timeout(Duration.ofMinutes(5))
				.POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
				.build();
		HttpResponse<String> response = WaveHttp.send(
				request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		if (response.statusCode() != 200) {
			throw new IllegalStateException("HTTP " + response.statusCode() + " "
					+ (response.body() == null ? "" : response.body().strip()));
		}
	}

	private static void field(java.io.ByteArrayOutputStream out, String boundary,
			String name, String value) throws Exception {
		out.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + name
				+ "\"\r\n\r\n" + (value == null ? "" : value) + "\r\n")
				.getBytes(StandardCharsets.UTF_8));
	}

	private static void filePart(java.io.ByteArrayOutputStream out, String boundary,
			String name, String filename, String type, byte[] data) throws Exception {
		out.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + name
				+ "\"; filename=\"" + filename + "\"\r\nContent-Type: " + type + "\r\n\r\n")
				.getBytes(StandardCharsets.UTF_8));
		out.write(data);
		out.write("\r\n".getBytes(StandardCharsets.UTF_8));
	}

	/** Asks the backend to prepare the track and tell us about it. */
	public static Track resolve(String url) throws Exception {
		Minecraft mc = Minecraft.getInstance();
		var user = mc.getUser();
		String serverId=xyz.w4ve.wavemotes.client.upload.Proof.mojangServerId();
		mc.getMinecraftSessionService().joinServer(
				user.getProfileId(), user.getAccessToken(), serverId);
		String form = "username=" + encode(user.getName())
				+ "&serverId=" + encode(serverId)
				+ "&url=" + encode(url);
		HttpRequest request = HttpRequest.newBuilder(URI.create(resolveUrl()))
				.header("Content-Type", "application/x-www-form-urlencoded")
				.header("User-Agent", "WaveChat/" + WaveMotes.MOD_ID)
				// yt-dlp needs a few seconds on a track nobody has asked for yet.
				.timeout(Duration.ofMinutes(5))
				.POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
				.build();
		HttpResponse<String> response = WaveHttp.send(
				request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		String body = response.body() == null ? "" : response.body().strip();
		if (response.statusCode() != 200) {
			throw new IllegalStateException(body.isEmpty()
					? "HTTP " + response.statusCode() : body);
		}
		JsonObject json = JsonParser.parseString(body).getAsJsonObject();
		String id = json.get("id").getAsString();
		String art = json.has("art") ? json.get("art").getAsString() : "";
		return new Track(id,
				json.has("title") ? json.get("title").getAsString() : id,
				json.has("artist") ? json.get("artist").getAsString() : "",
				art.isEmpty() ? null : files() + art,
				json.has("seconds") ? json.get("seconds").getAsDouble() : 0.0);
	}

	/**
	 * Starts fetching the track and hands back something playable at once.
	 *
	 * <p>This is what a music bot sounds like: the needle drops on the first
	 * kilobytes instead of on the last. Eight megabytes take a few seconds to
	 * arrive and there is no reason to spend them looking at a status line, so
	 * the file is written and read at the same time.
	 *
	 * @param fresh ask past every cache in the way, for a track just uploaded
	 */
	private static Audio stream(Track track,boolean fresh)throws Exception{return stream(track,fresh,0);}
    private static Audio stream(Track track, boolean fresh,long ticket) throws Exception {
        if(!current(ticket))throw new java.util.concurrent.CancellationException();
		Path file = cacheDir().resolve(safeName(track.id()) + ".ogg");
		HttpResponse<InputStream> response = ask(track, fresh);
		// The status is checked BEFORE writing anything. Without this, a track the
		// server does not have came back as nginx's 404 page and was cached as if it
		// were the song: 153 bytes of HTML named .ogg, and nothing ever played again
		// because the cache looked full.
		if (response.statusCode() != 200) {
			try (InputStream ignored = response.body()) {
				// Drain and drop: the body of an error is of no use here.
			}
			throw new NotOnServer("HTTP " + response.statusCode());
		}
		StreamingDownload live = StreamingDownload.start(response::body, file);
		registerFlight(live,ticket,null);
		try {
			live.awaitStart();
		} catch (Exception e) {
			live.close();
			throw e;
		}
		prune();
		return new Audio(live::open, live);
	}

	private static HttpResponse<InputStream> ask(Track track, boolean fresh) throws Exception {
		String url = files() + safeName(track.id()) + ".ogg";
		HttpRequest.Builder builder = HttpRequest.newBuilder()
				.header("User-Agent", "WaveChat/" + WaveMotes.MOD_ID)
				.timeout(Duration.ofMinutes(5))
				.GET();
		if (fresh) {
			builder.uri(URI.create(url + "?fresh=" + System.nanoTime()))
					.header("Cache-Control", "no-cache");
		} else {
			builder.uri(URI.create(url));
		}
		return WaveHttp.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream());
	}

	/**
	 * Downloads the track, all of it, before returning.
	 *
	 * <p>Joining somebody's session is the one place that needs the whole file
	 * first: the length lives in the last page of the Ogg, and where the needle
	 * goes depends on knowing it.
	 */
	/**
	 * Gets a track by whatever means work, and waits for all of it.
	 *
	 * <p>What joining somebody's session needs: the whole file, because where the
	 * needle goes depends on the length, and the length lives in the last page of
	 * the Ogg. Unlike {@link #download}, this falls back to fetching it here when
	 * the server has not got it.
	 */
	public static Path fetch(Track track)throws Exception{return fetch(track,0);}
    static Path fetch(Track track,long ticket) throws Exception {
		Path cached = cached(track.id());
		if (cached != null) {
			return cached;
		}
		// **Asked for a few times before giving up on the server.** Whoever put
		// the song on is uploading it right now, in the background, so joining
		// them a second later lands in the gap: the server does not have it yet,
		// and going to YouTube instead means every listener downloading the same
		// song separately, on connections YouTube may well turn away.
		for (int wait = 0; wait < SHARE_WAIT_TRIES; wait++) {
			try {
				Audio ready = stream(track,wait>0,ticket);
				Path here = ready.finished();
				return here != null ? here : awaitComplete(ready.live());
			} catch (NotOnServer notYet) {
				Thread.sleep(SHARE_WAIT_MILLIS);
			}
		}
		Audio audio = obtain(track, "https://www.youtube.com/watch?v="
				+ safeName(track.id()),message->{},ticket);
		Path done = audio.finished();
		return done != null ? done : awaitComplete(audio.live());
	}

	public static Path download(Track track) throws Exception {
		Path cached = cached(track.id());
		if (cached != null) {
			return cached;
		}
		Audio audio = stream(track, false);
		return awaitComplete(audio.live());
	}

	/**
	 * Keeps the downloaded songs under a sane size.
	 *
	 * <p>Without this the folder only ever grew: a song is small, but a year of
	 * somebody's music is not, and nothing was ever deleting any of it. Oldest by
	 * <b>last played</b>, not by when it arrived, so a song that keeps coming back
	 * survives however old it is.
	 */
	private static void prune() {
		try (var files = Files.list(cacheDir())) {
			List<Path> tracks = files.filter(Files::isRegularFile)
					.filter(p -> p.toString().endsWith(".ogg"))
					// Never the one arriving right now: it is the newest and would
					// be the last to go, but deleting the file being written is
					// not a thing to leave to luck.
					.filter(p -> !Files.exists(StreamingDownload.markerOf(p)))
					.sorted(Comparator.comparingLong(MusicService::lastUsed))
					.collect(java.util.stream.Collectors.toList());
			long total = 0;
			for (Path track : tracks) {
				total += Files.size(track);
			}
			for (Path track : tracks) {
				if (total <= CACHE_BYTES) {
					break;
				}
				long size = Files.size(track);
				Files.deleteIfExists(track);
				total -= size;
			}
		} catch (Exception e) {
			WaveMotes.LOGGER.debug("[WaveChat] could not tidy the music cache: {}", e.toString());
		}
	}

	private static long lastUsed(Path file) {
		try {
			return Files.readAttributes(file, java.nio.file.attribute.BasicFileAttributes.class)
					.lastAccessTime().toMillis();
		} catch (Exception ignored) {
			return 0;
		}
	}

	/** Half a gigabyte is around three hundred songs, and nobody notices it. */
	private static final long CACHE_BYTES = 512L * 1024 * 1024;

	/** Every Ogg begins with these four bytes. Anything else is not the song. */
	private static boolean looksLikeOgg(Path file) throws Exception {
		byte[] head = new byte[4];
		try (InputStream in = Files.newInputStream(file)) {
			if (in.read(head) != 4) {
				return false;
			}
		}
		return head[0] == 'O' && head[1] == 'g' && head[2] == 'g' && head[3] == 'S';
	}

	/** The server does not have this track (yet). Not an error worth showing. */
	public static final class NotOnServer extends Exception {
		public NotOnServer(String message) {
			super(message);
		}
	}

	/** The cached file of a track, or null if it is not downloaded. */
	public static Path cached(String id) {
        if(id!=null&&(id.indexOf('/')>=0||id.indexOf('\\')>=0||id.toLowerCase(java.util.Locale.ROOT).endsWith(".ogg"))){
            try{Path local=MusicFiles.resolve(id);if(local!=null&&looksLikeOgg(local))return local;}catch(Exception ignored){}
        }
		Path file = cacheDir().resolve(safeName(id) + ".ogg");
		try {
			Path marker = StreamingDownload.markerOf(file);
			if (Files.exists(marker)) {
				// Half a song. Either somebody is downloading it right now, in
				// which case it is not ours to touch, or the game was closed
				// while it arrived and what is on disk stops at the middle.
				if (System.currentTimeMillis()
						- Files.getLastModifiedTime(marker).toMillis() < STALE_MILLIS) {
					return null;
				}
				Files.deleteIfExists(file);
				Files.deleteIfExists(marker);
				return null;
			}
			// A file left behind by an older version may not be audio at all; better
			// to throw it away than to keep refusing to play a song forever.
			if (Files.isRegularFile(file) && looksLikeOgg(file)) {
				return file;
			}
			Files.deleteIfExists(file);
		} catch (Exception ignored) {
			// Unreadable is the same as not there.
		}
		return null;
	}

	/** How long to wait for somebody else to fetch what we cannot. */
	private static final int RELAY_TRIES = 12;
	private static final long RELAY_WAIT_MILLIS = 2500;

	/** How long to give the sharer before fetching a song ourselves. */
	private static final int SHARE_WAIT_TRIES = 6;
	private static final long SHARE_WAIT_MILLIS = 2500;

	/** After this long without being touched, a download is not happening. */
	private static final long STALE_MILLIS = 60_000;

	/**
	 * An id can only ever be a file name, never a path: it arrives from a message
	 * and this is what stops {@code ../../} from meaning anything.
	 */
	public static String safeName(String id) {
		return id == null ? "" : id.replaceAll("[^A-Za-z0-9_-]", "");
	}

	private static String base() {
		String url = xyz.w4ve.wavemotes.client.hub.Hubs.music();
		return url.endsWith("/") ? url : url + "/";
	}

    private static String files(){String url=xyz.w4ve.wavemotes.client.hub.Hubs.musicFiles();return url.endsWith("/")?url:url+"/";}

	private static String resolveUrl() {
		return base() + "resolve";
	}

	private static String encode(String value) {
		return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
	}

	private static String randomServerId() {
		byte[] bytes = new byte[20];
		new java.security.SecureRandom().nextBytes(bytes);
		StringBuilder out = new StringBuilder(40);
		for (byte b : bytes) {
			out.append(String.format("%02x", b & 0xFF));
		}
		return out.toString();
	}

	private static String reason(Exception e) {
		String message = e.getMessage();
		return message == null || message.isBlank() ? e.toString() : message;
	}
}
