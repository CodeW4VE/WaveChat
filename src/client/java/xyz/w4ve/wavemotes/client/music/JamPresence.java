package xyz.w4ve.wavemotes.client.music;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.WaveChatScope;
import xyz.w4ve.wavemotes.client.WaveHttp;
import xyz.w4ve.wavemotes.client.WaveMotesConfig;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Who else is listening to the same thing.
 *
 * <p>Asked for as something that should be known "in a way that is not annoying",
 * so it is a line of small grey text under the record and nothing else: no
 * message in chat, no sound, no popup. Somebody who does not care never notices
 * it is there.
 *
 * <p>It is a heartbeat, not a room. Every so often the client says "still on this
 * one" and gets back who else said the same; stop listening, close the game or
 * lose the connection and you simply stop being on the list within a minute.
 * There is nothing to leave and nothing to clean up.
 */
public final class JamPresence {
	private JamPresence() {}

	/**
	 * Well under the server's window, so a slow tick does not drop anyone.
	 *
	 * <p>Only the quiet "still here" beat waits this long. Anything the others
	 * need to know about — a new song, a moved needle — is sent the moment it
	 * happens, because fifteen seconds of a jam playing two different things is
	 * not a jam.
	 */
	private static final long BEAT_MILLIS = 15_000;

	/**
	 * How often to ask when there is somebody else in the room.
	 *
	 * <p>Whoever puts a song on says so at once, but the others only find out
	 * when they next ask, and asking every fifteen seconds meant the song
	 * starting up to twenty seconds later for them. In a jam that is the
	 * difference between listening together and taking turns.
	 *
	 * <p>The cost is small and worth naming: a handful of tiny requests a minute
	 * per person, and only while somebody is actually sharing a room. Alone, the
	 * slow beat is plenty, because there is nobody to be out of step with.
	 */
	private static final long TOGETHER_MILLIS = 2_500;

	/** How long to wait before the next beat, given who is around. */
	private static long beatEvery() {
		return room.isEmpty() || listeners.isEmpty() ? BEAT_MILLIS : TOGETHER_MILLIS;
	}

	private static final AtomicBoolean SENDING = new AtomicBoolean();
	private static volatile String token = "";
	private static volatile String lastTrack = "";
	private static volatile long lastBeat;
	/** The needle's reference instant last time we spoke, to notice a seek. */
	private static volatile long lastEpoch;
	/** Whether we were paused last time we spoke, to notice the change. */
	private static volatile boolean lastPaused;
	/**
	 * A move bigger than this is somebody dragging the needle, not the clocks
	 * disagreeing. Two seconds is well over the drift and well under a nudge.
	 */
	private static final long SEEK_MILLIS = 2000;
	private static volatile List<String> listeners = List.of();
	/** The room we are in, if the server put us in one. */
	private static volatile String room = "";
	private static volatile String roomName = "";
	/** The short token, so chat can prove who is talking without asking Mojang. */
	private static volatile String chatToken = "";
	/** The turn we last heard about, so a late beat cannot undo somebody's choice. */
	private static volatile int seq;
	private static final java.util.concurrent.atomic.AtomicLong choices = new java.util.concurrent.atomic.AtomicLong();
	private static volatile long acknowledgedChoice;
    private static volatile String activeBackend="";
    private static volatile String silencedTrack="";
    private static volatile String roomTrack="";
    private static volatile String pendingChoice="";
	/** What the room says is playing, when it is not what we have on. */
	private static volatile String wantedTrack = "";
	/** When the chase started, so one that never arrives does not last for ever. */
	private static volatile long wantedSince;
	private static final long CHASE_GIVE_UP_MILLIS = 45_000;
	private static volatile long wantedEpoch;
	private static volatile String wantedTitle = "";
	private static volatile String wantedArtist = "";
	private static volatile boolean wantedPaused;

	/** The key of the jam this client is in, or empty. */
	public static String room() {
		return room;
	}

	/** Its name, or empty if nobody has named it. */
	public static String roomName() {
		return roomName;
	}

	public static String token() {
		return chatToken;
	}

	/**
	 * The short token, asked for once when this player is not listening to
	 * anything (listening already brings one). Reading your groups and their
	 * chat takes it: they are yours. Off the render thread only.
	 */
	public static String ensureToken() throws Exception {
		String known = chatToken;
		if (!known.isEmpty()) {
			return known;
		}
		var mc = Minecraft.getInstance();
		var user = mc.getUser();
		String serverId = xyz.w4ve.wavemotes.client.upload.Proof.mojangServerId();
		mc.getMinecraftSessionService().joinServer(user.getProfileId(), user.getAccessToken(), serverId);
		String url = xyz.w4ve.wavemotes.client.hub.Hubs.music();
		HttpRequest request = HttpRequest.newBuilder(URI.create((url.endsWith("/") ? url : url + "/") + "session"))
				.header("Content-Type", "application/x-www-form-urlencoded")
				.header("User-Agent", "WaveChat/" + WaveMotes.MOD_ID)
				.timeout(Duration.ofSeconds(20))
				.POST(HttpRequest.BodyPublishers.ofString("username=" + encode(user.getName())
						+ "&serverId=" + encode(serverId), StandardCharsets.UTF_8))
				.build();
		HttpResponse<String> response = WaveHttp.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		if (response.statusCode() != 200) {
			throw new IllegalStateException("HTTP " + response.statusCode());
		}
		String token = JsonParser.parseString(response.body()).getAsJsonObject().get("token").getAsString();
		chatToken = token;
		return token;
	}

	/** The hub no longer knows that token (it expired, or the hub restarted). */
	public static void forgetToken(String token) {
		if (token.equals(chatToken)) {
			chatToken = "";
		}
	}

	/** Told the name changed, so the screen does not wait for the next beat. */
	public static void nameIs(String name) {
		roomName = name == null ? "" : name;
	}

	/**
	 * Says the next beat should carry a different room.
	 *
	 * <p>Joining a named jam is two things at once: the music starts, and this
	 * client starts saying it belongs to that room. Without the second one the
	 * server would put it back into whatever anonymous jam matches the song, and
	 * it would fall straight out of the room it just joined.
	 */
	/** Leaves the room for good, which stopping the music does not do. */
	public static void leave() {
        choices.incrementAndGet();wantedTrack="";listeners=List.of();silencedTrack="";pendingChoice="";seq=0;
		room = "";
		roomName = "";
		lastTrack = "";
	}

	public static void enter(String key) {
        choices.incrementAndGet();acknowledgedChoice=choices.get();wantedTrack="";listeners=List.of();silencedTrack="";pendingChoice="";seq=0;
		room = key == null ? "" : key;
		lastTrack = "";
	}

	/** Who else is on the same track. Empty when alone, or when not known yet. */
	public static List<String> listeners() {
		return listeners;
	}

	/**
	 * Takes note of what the room is playing, and puts it on if it is not ours.
	 *
	 * <p>This is what makes a jam a jam: one thing sounds and everybody hears it,
	 * so whoever puts a song on puts it on for the room. Following happens on the
	 * game thread and only when the track really is a different one, because
	 * restarting the song you are already playing would be a skip backwards every
	 * fifteen seconds.
	 */
	private static void follow(JsonObject json) {
        if(json.has("track"))roomTrack=json.get("track").getAsString();
        if(MusicService.selecting()||!pendingChoice.isEmpty()||(MusicPlayer.isPlaying()&&MusicPlayer.track()!=null&&MusicPlayer.track().local()))return;
		if (!json.has("track")) {
			return;
		}
        String next=json.get("track").getAsString();roomTrack=next;
        if(next.equals(silencedTrack))return;
        silencedTrack="";
		// The room's pause is everybody's pause: one person stopping stops the
		// music, not their copy of it. Resuming arrives as a new reference
		// instant, so carrying on is the seek that everybody already follows.
		boolean roomPaused = json.has("paused") && json.get("paused").getAsBoolean();
		if (roomPaused != MusicPlayer.paused() && MusicPlayer.track() != null) {
			MusicPlayer.setPaused(roomPaused);
			lastPaused = roomPaused;
		}
		String wanted = json.get("track").getAsString();
		if (wanted.isEmpty()) {
			return;
		}
		long epoch = json.has("epoch") ? json.get("epoch").getAsLong() : 0L;
		Track playing = MusicPlayer.track();
		String mine = playing == null ? "" : MusicService.safeName(playing.id());
		if (wanted.equals(mine)) {
			if(roomPaused){double heldAt=json.has("paused_at")?json.get("paused_at").getAsDouble():0;if(Math.abs(MusicPlayer.position()-heldAt)>.1)MusicPlayer.followPaused(heldAt);return;}
			// Same song, different place in it: somebody dragged the needle and
			// everybody follows. Nothing is fetched, the needle simply moves,
			// which is what makes a shared seek instant.
			if (epoch > 0 && Math.abs(epoch - MusicPlayer.sessionEpoch()) > SEEK_MILLIS) {
				lastEpoch = epoch;
				MusicPlayer.followSession(epoch);
			}
			return;
		}
		if (wanted.equals(wantedTrack) && epoch == wantedEpoch && roomPaused == wantedPaused) return;
		wantedTrack = wanted;
		wantedPaused = roomPaused;
		wantedSince = System.currentTimeMillis();
		wantedEpoch = epoch;
		// Marked as ours BEFORE it starts. Otherwise the beat that follows sees a
		// track it does not recognise, sends it as if this client had chosen it,
		// and two people following each other bounce the room between two songs.
		lastTrack = wanted;
		lastEpoch = epoch;
		wantedTitle = json.has("title") ? json.get("title").getAsString() : wanted;
		wantedArtist = json.has("artist") ? json.get("artist").getAsString() : "";
		WaveMotes.LOGGER.info("[WaveChat] the jam moved on to {}: following", wantedTitle);
		long choice = choices.get();
		String joiningRoom = room;
		double heldAt = json.has("paused_at") ? json.get("paused_at").getAsDouble() : 0;
		JamInvite.join(wanted, epoch, wantedTitle, wantedArtist, roomPaused, heldAt,
				() -> choice == choices.get() && joiningRoom.equals(room)
						&& wanted.equals(wantedTrack) && epoch == wantedEpoch && roomPaused == wantedPaused,
				message -> { });
	}

	/** What the room is playing, for a screen that wants to say so. */
	public static String wantedTitle() {
		return wantedTitle;
	}

	/**
	 * Answers straight away instead of waiting for the next beat.
	 *
	 * <p>Called when this client puts a song on: the room should hear about it
	 * now, not up to fifteen seconds later.
	 */
	public static void cancelFollowing(){choices.incrementAndGet();acknowledgedChoice=choices.get();wantedTrack="";}
    public static void stoppedLocally(String id){cancelFollowing();pendingChoice="";silencedTrack=roomTrack.isEmpty()?id:roomTrack;lastBeat=0;lastTrack="\u0000";}
    private static void resetBackend(String endpoint){
        if(endpoint.equals(activeBackend))return;
        activeBackend=endpoint;token="";chatToken="";room="";roomName="";listeners=List.of();seq=0;
        wantedTrack="";silencedTrack="";pendingChoice="";roomTrack="";lastTrack="";lastBeat=0;lastEpoch=0;lastPaused=false;
        choices.incrementAndGet();acknowledgedChoice=choices.get();
    }
    public static void speakNow() {
        silencedTrack="";
        Track selected=MusicPlayer.track();pendingChoice=selected==null?"":MusicService.safeName(selected.id());
		choices.incrementAndGet();
		lastBeat = 0;
		lastTrack = "\u0000";
		// Whatever just started here is the truth now, so any chase is over:
		// either it arrived, or the person changed their mind and chose something
		// else while it was still coming.
		wantedTrack = "";
	}

	/** Called from the client tick. Does nothing almost every time it runs. */
	public static void tick() {
		if (!WaveChatScope.active()) {
			return;
		}
        resetBackend(xyz.w4ve.wavemotes.client.hub.Hubs.music());
		Track track = MusicPlayer.track();
		boolean playing = MusicPlayer.isPlaying() && track != null && !track.local();
		String id = playing ? MusicService.safeName(track.id()) : "";
		long now = System.currentTimeMillis();

		// **While catching up, say what we are catching up TO.**
		//
		// Following a song means downloading it, which takes seconds, and during
		// those seconds this client is still playing the previous one. It has
		// already been told the room's new state, though, so its beat counted as
		// up to date, and a beat that is up to date and names a different song is
		// read as somebody choosing: the room was dragged back to the old track
		// by the very client that was on its way to the new one.
		//
		// Saying the destination instead of the origin removes the contradiction
		// entirely: nobody can revert a change they are in the middle of
		// accepting.
		if (!wantedTrack.isEmpty()) {
			if (wantedTrack.equals(id)) {
				wantedTrack = "";
			} else if (now - wantedSince > CHASE_GIVE_UP_MILLIS) {
				// It never arrived: the download failed, or this computer is one
				// YouTube will not serve. Saying we are on our way to a song that
				// is never coming would keep the room stuck on it.
				WaveMotes.LOGGER.debug("[WaveChat] gave up catching up to {}", wantedTitle);
				wantedTrack = "";
			} else {
				id = wantedTrack;
			}
		}

		// A change of track is worth saying at once; otherwise the others would show
		// you on the old one for the best part of a minute.
		//
		// **So is moving the needle**, and that one is not a change of track: the
		// id is the same and only the instant moves. Without noticing it here, a
		// seek travelled at the speed of the heartbeat — up to fifteen seconds of
		// two people in the same jam listening to different parts of the song, and
		// the server treating the stale beat as somebody wanting to go back.
		// **Pausar es de la sala**: en una jam suena una cosa y la oyen todos, asi
		// que parar es parar la musica, no la copia de uno. Con la aguja quieta el
		// instante de referencia se aleja un segundo por segundo, asi que mientras
		// esta en pausa no se manda como salto (seria un salto enorme cada vez) y
		// se cuenta aparte, con el segundo exacto donde se quedo.
		boolean held = !wantedTrack.isEmpty()?wantedPaused:MusicPlayer.paused();
		boolean chasing = !wantedTrack.isEmpty();
		long epochNow = chasing ? wantedEpoch
				: playing && !held ? MusicPlayer.sessionEpoch() : lastEpoch;
		boolean moved = !chasing && playing && !held
				&& Math.abs(epochNow - lastEpoch) > SEEK_MILLIS;
		boolean pauseChanged = held != lastPaused;
		boolean changed = !id.equals(lastTrack) || moved || pauseChanged;
		if (!changed && now - lastBeat < beatEvery()) {
			return;
		}
		if (!changed && id.isEmpty() && room.isEmpty()) {
			return;
		}
		if (id.isEmpty()) {
			listeners = List.of();
			// **The room is NOT left here.** Pressing stop means "I am not
			// listening", not "I am leaving": you stay in the jam, keep its chat
			// and hear the next song somebody puts on. Leaving is its own action.
			// Clearing the room here also meant the next beat could not say which
			// jam it belonged to, so stopping once dropped you out for good.
		}
		// The instant the track started, on everybody's clock, travels with the
		// beat: it is what tells two people listening TOGETHER apart from two
		// people listening to the same song on their own, and what lets a third
		// person join the right one of the two.
		boolean catchingUp = !wantedTrack.isEmpty();
        boolean sent=beat(id,
				catchingUp ? wantedEpoch : playing ? epochNow : 0L,
				catchingUp ? wantedTitle : playing ? track.title() : "",
				catchingUp ? wantedArtist : playing ? track.artist() : "",
				held,MusicPlayer.position());
        if(sent){lastTrack=id;lastBeat=now;lastEpoch=epochNow;lastPaused=held;}
	}

	private static boolean beat(String id, long epoch, String title, String artist,
			boolean held, double at) {
		if (!SENDING.compareAndSet(false, true))return false;
        String endpoint=url();String backend=activeBackend;String sentToken=token;
		long choice = choices.get();
		boolean deliberate = choice > acknowledgedChoice;
		String requestedRoom = room;
		int knownSequence = seq;
		CompletableFuture.runAsync(() -> {
			try {
				Minecraft mc = Minecraft.getInstance();
				String form = "id=" + encode(id) + "&epoch=" + epoch
						+ "&title=" + encode(title) + "&artist=" + encode(artist)
						+ "&room=" + encode(requestedRoom) + "&seq=" + knownSequence
						+ "&change=" + (deliberate ? 1 : 0)
						+ "&paused=" + (held ? 1 : 0) + "&pos=" + String.format(
								java.util.Locale.ROOT, "%.2f", at)
						// Whether this computer can fetch a song at all. Somebody YouTube
						// turns away cannot add music by themselves, and this is what lets
						// the server hand their request to somebody who can, and who
						// said yes to helping.
						+ "&canfetch=" + (FetchRelay.helps() && LocalFetch.available() ? 1 : 0)
						// The length, so a server that keeps no songs (and has no file
						// to measure) still knows when this one ends.
						+ "&seconds=" + String.format(java.util.Locale.ROOT, "%.1f",
								Math.max(0.0, MusicPlayer.length()));
				if (!sentToken.isEmpty()) {
					form += "&token=" + encode(sentToken);
				} else {
					// Only the first time: after that a short token stands in, so this
					// does not knock on Mojang's door every fifteen seconds.
					var user = mc.getUser();
					String serverId=xyz.w4ve.wavemotes.client.upload.Proof.mojangServerId();
					mc.getMinecraftSessionService().joinServer(
							user.getProfileId(), user.getAccessToken(), serverId);
					form += "&username=" + encode(user.getName())
							+ "&serverId=" + encode(serverId);
				}
				HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint))
						.header("Content-Type", "application/x-www-form-urlencoded")
						.header("User-Agent", "WaveChat/" + WaveMotes.MOD_ID)
						.timeout(Duration.ofSeconds(20))
						.POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
						.build();
				HttpResponse<String> response = WaveHttp.send(
						request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
				if (response.statusCode() != 200) {
					// A rejected token is a stale one: dropping it makes the next beat
					// authenticate properly instead of failing for ever.
                    if(backend.equals(activeBackend)&&endpoint.equals(url())){token="";lastBeat=0;}
					return;
				}
				JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
                mc.execute(()->{
				// The player can choose a track or leave while the request is in flight.
				// Its old response must not overwrite that newer decision.
				if(choice!=choices.get()||!requestedRoom.equals(room)||!backend.equals(activeBackend)||!endpoint.equals(url()))return;
				acknowledgedChoice = choice;
                if(!pendingChoice.isEmpty()&&id.equals(pendingChoice))pendingChoice="";
				if (json.has("token")) {
					token = json.get("token").getAsString();
					chatToken = token;
				}
				List<String> names = new java.util.ArrayList<>();
				for (var element : json.getAsJsonArray("listeners")) {
					names.add(element.getAsString());
				}
				listeners = List.copyOf(names);
				room = json.has("room") ? json.get("room").getAsString() : "";
				roomName = json.has("name") ? json.get("name").getAsString() : "";
					seq = json.has("seq") ? json.get("seq").getAsInt() : seq;
					if (json.has("fetch") && json.get("fetch").isJsonObject()) {
						// Somebody on this server cannot fetch what they asked for.
						FetchRelay.take(json.getAsJsonObject("fetch"));
					}
					if (json.has("did") && json.get("did").isJsonObject()) {
						JamActivity.offer(room, json.getAsJsonObject("did"));
					}
					follow(json);
                });
			} catch (Exception e) {
				WaveMotes.LOGGER.debug("[WaveChat] presence beat failed: {}", e.toString());
			} finally {
				SENDING.set(false);
			}
		});
        return true;
	}

	/** One quiet line under the record. Draws nothing when nobody else is there. */
	public static void draw(GuiGraphics graphics, int x, int y, int shade) {
		List<String> people = listeners;
		if (people.isEmpty()) {
			return;
		}
		String text = people.size() <= 2
				? String.join(", ", people)
				: people.get(0) + " +" + (people.size() - 1);
		Minecraft mc = Minecraft.getInstance();
		graphics.drawString(mc.font, "♪ " + text, x, y, shade | 0x77AA88, true);
	}

	private static String url() {
		String base = xyz.w4ve.wavemotes.client.hub.Hubs.music();
		return (base.endsWith("/") ? base : base + "/") + "listening";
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
}
