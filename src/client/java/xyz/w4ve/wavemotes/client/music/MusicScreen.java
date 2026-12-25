package xyz.w4ve.wavemotes.client.music;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.util.function.Consumer;

import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.WaveChatScreen;
import xyz.w4ve.wavemotes.client.WaveChatTabs;

import net.minecraft.client.Minecraft;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * The music screen: what is playing, and what else there is to play.
 *
 * <p>Reached from the pause menu next to Messages, because a command is fine for
 * testing and nobody is going to type a file path to put a song on.
 *
 * <p>The progress bar is <b>clickable</b>, which is the point of this whole
 * feature: every client already holds the track, so dragging the needle is local
 * and instant, and later the same gesture will move a whole listening session,
 * since a session seek is only a new reference instant to hand around.
 *
 * <p>The list is local files for now. When the server side lands this is where
 * the shared queue goes, and the layout is already built for it.
 */
public class MusicScreen extends Screen implements WaveChatScreen {

	private final Screen parent;
	private List<Path> library = List.of();
	private int scroll;
	private EditBox link;
	private Component status = Component.empty();
	/** What the last search turned up, waiting to be picked. */
	private List<Track> results = List.of();
	/** The same, when what was searched for were records. */
	private List<YouTubeSearch.Album> albums = List.of();
	/**
	 * The record being looked inside, if any.
	 *
	 * <p>Pressing an album used to do two things at once without asking: start
	 * the first song and queue the other twelve. Opening it instead is one thing,
	 * and then the record is there to be read: put it all on, line it all up, or
	 * take the one song off it you actually wanted.
	 */
	private YouTubeSearch.Album openAlbum;
	private List<Track> albumTracks = List.of();
	private volatile boolean loadingAlbum;
	private volatile boolean searching;
	private Button installButton;
    private Button engineButton;
    private CatalogSearch.Engine engine(){return CatalogSearch.Engine.parse(xyz.w4ve.wavemotes.client.WaveMotesConfig.get().musicSearchEngine);}
	private Button queueButton;
	private MusicControlButton pauseButton;
	private Button skipButton;
	private Button backButton;

	/**
	 * The row being dragged in the queue, or -1.
	 *
	 * <p>Pressing a row and pressing-and-dragging it start the same way, so which
	 * one it was is only known on release: if the pointer never moved to another
	 * row it was a click and the song plays, and if it did it was a drag and
	 * nothing plays. Deciding on the way down would make every drag start the
	 * song it was only trying to move.
	 */
	private int dragFrom = -1;
	private boolean dragged;
	/** What is in the search box, kept across rebuilds of the screen. */
	private String typed = "";

	/**
	 * What the list underneath is showing.
	 *
	 * <p>Albums used to work only if you already knew they did: paste the link of
	 * a playlist and it queued the lot, with nothing on screen saying so. Making
	 * it a tab is what turns a hidden trick into something you can find.
	 */
	private enum View { SONGS, ALBUMS, QUEUE }

	/**
	 * Which tab is showing.
	 *
	 * <p>Static on purpose: closing the screen and opening it again used to land
	 * you back on Songs, so somebody who put an album on and came back to see
	 * which track was playing found the local files and thought the queue had
	 * been thrown away. A screen that forgets what you were looking at is a
	 * screen you have to navigate twice.
	 */
	private static View lastView = View.SONGS;

	private View view = MusicQueue.size() > 0 && lastView == View.SONGS
			? View.QUEUE : lastView;

	/**
	 * Where the list came from, in words, for the corner of the screen.
	 *
	 * <p>Asked for outright: it should be possible to see which platform this is
	 * pulling from. Everything here is YouTube, but "everything is YouTube" is
	 * something the person using it has no way of knowing, and a search that
	 * quietly answered from somewhere else would be worse.
	 */
	private Component source = Component.empty();
	/** 0 to 1 while a tool is downloading, -1 when nothing is. */
	private volatile float installProgress = -1;
	private boolean askedToHelp;

	private static final int ROW = 22;
	/** How many results to offer. More than this and it stops being a choice. */
	private static final int RESULTS = 5;
	/** Cap on a record. Beyond this it is not an album, it is somebody's whole library. */
	private static final int ALBUM_MAX = 50;
	private static final int PANEL = 340;
	/** Alto de la tarjeta de "suena ahora". */
	private static final int CARD = 62;
	private static final int CARD_TOP = 30;
	private static final int ART = 48;
	private static final int BAR_TOP = CARD_TOP + CARD + 30;
	/** The row of tabs that says what the list below is. */
	private static final int VIEW_TOP = BAR_TOP + 24;
	private static final int LIST_TOP = VIEW_TOP + 26;

	public MusicScreen(Screen parent) {
		super(Component.translatable("wavechat.music.title"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		WaveChatTabs.add(this, WaveChatTabs.Tab.MUSIC, parent, this::addRenderableWidget);
		this.library = MusicFiles.library();
		int panelX = this.width / 2 - PANEL / 2;

		int controls = CARD_TOP + CARD + 4;
		backButton = addRenderableWidget(new MusicControlButton(panelX, controls,
				MusicControlButton.Icon.PREVIOUS, "wavechat.music.back_tip", b -> MusicPlayer.back()));
		addRenderableWidget(new MusicControlButton(panelX + 28, controls,
				MusicControlButton.Icon.REWIND, "wavechat.music.rewind_tip",
				b -> MusicPlayer.nudge(-MusicPlayer.NUDGE_SECONDS)));
		pauseButton = addRenderableWidget(new MusicControlButton(panelX + 56, controls,
				MusicPlayer.paused() ? MusicControlButton.Icon.PLAY : MusicControlButton.Icon.PAUSE,
				MusicPlayer.paused() ? "wavechat.music.resume_tip" : "wavechat.music.pause_tip",
				b -> MusicPlayer.togglePause()));
		skipButton = addRenderableWidget(new MusicControlButton(panelX + 84, controls,
				MusicControlButton.Icon.NEXT, "wavechat.music.skip_tip", b -> MusicPlayer.skip()));
		skipButton.active = MusicQueue.size() > 0;
		addRenderableWidget(new MusicControlButton(panelX + 112, controls,
				MusicControlButton.Icon.STOP, "wavechat.music.stop_tip", b -> MusicPlayer.stopByUser()));
		addRenderableWidget(new MusicControlButton(panelX + 140, controls,
				MusicControlButton.Icon.FORWARD, "wavechat.music.forward_tip",
				b -> MusicPlayer.nudge(MusicPlayer.NUDGE_SECONDS)));

		addRenderableWidget(new AbstractSliderButton(panelX + 168, controls, PANEL - 168, 20,
				Component.translatable("wavechat.music.volume",
						Math.round(MusicPlayer.volume() * 100)),
				MusicPlayer.volume()) {
			@Override
			protected void updateMessage() {
				setMessage(Component.translatable("wavechat.music.volume",
						Math.round(this.value * 100)));
			}

			@Override
			protected void applyValue() {
				MusicPlayer.setVolume((float) this.value);
			}
		});

		// Paste a link and it plays. The server prepares it once and everybody
		// downloads the same file, so the second person to ask has it instantly.
		link = new EditBox(this.font, panelX, BAR_TOP, PANEL - 82, 20,
				Component.translatable("wavechat.music.link"));
		link.setMaxLength(400);
		link.setHint(Component.translatable("wavechat.music.link_hint"));
		// What was typed survives the screen being rebuilt. Every tab change and
		// every album opened builds the widgets again, and a box that empties
		// itself when you press Albums loses the words you were about to search
		// for. It is also what lets pressing Albums search again for the same
		// thing, which is the whole point of that tab.
		link.setValue(typed);
		link.setResponder(value -> typed = value);
		addRenderableWidget(link);
		addRenderableWidget(Button.builder(Component.translatable("wavechat.music.play"),
						b -> searchNow())
				.bounds(panelX + PANEL - 52, BAR_TOP, 52, 20).build());
        engineButton=addRenderableWidget(Button.builder(Component.literal("..."),b->minecraft.setScreen(new MusicSearchOptionsScreen(this,engine(),view==View.ALBUMS,chosen->{
            var cfg=xyz.w4ve.wavemotes.client.WaveMotesConfig.get();cfg.musicSearchEngine=chosen.name();cfg.save();
            results=List.of();albums=List.of();openAlbum=null;albumTracks=List.of();scroll=0;status=Component.empty();source=Component.empty();
        }))).bounds(panelX+PANEL-78,BAR_TOP,22,20).tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("wavechat.music.engine.current",MusicSearchOptionsScreen.label(engine())))).build());
		setInitialFocus(link);
		// The handshake with YouTube is a second of the first search. Doing it
		// now, while the screen is opening, is a second nobody spends waiting.
		YouTubeSearch.warmUp();

		// Only when this machine cannot bring in new songs. It is an offer, never
		// something that happens on its own: this downloads a program and runs it.
		installButton = null;
		if (!LocalFetch.available()) {
			installButton = addRenderableWidget(Button.builder(
							Component.translatable("wavechat.music.install",
									ToolInstaller.approximateSize()),
							b -> installTool(false))
					.bounds(panelX, LIST_TOP + (openAlbum == null ? 0 : 52), PANEL, 20).build());
		} else if (!xyz.w4ve.wavemotes.client.hub.Hubs.musicCache() && !LocalFetch.canConvert()
				&& ToolInstaller.canInstallFfmpeg()) {
			// This server keeps no songs, so this computer turns each one into
			// something the game can play, and that takes ffmpeg. Asked, never done
			// on its own; usable as soon as it lands.
			installButton = addRenderableWidget(Button.builder(
							Component.translatable("wavechat.music.install_ffmpeg",
									ToolInstaller.ffmpegSize()),
							b -> installTool(true))
					.bounds(panelX, LIST_TOP + (openAlbum == null ? 0 : 52), PANEL, 20)
					.tooltip(net.minecraft.client.gui.components.Tooltip.create(
							Component.translatable("wavechat.music.install_ffmpeg_hint")))
					.build());
		}

		// Once, and only on servers where it matters: may this computer download
		// songs for people YouTube turns away? Until it is a yes, it does not.
		if (!askedToHelp && FetchRelay.shouldAsk()) {
			askedToHelp = true;
			xyz.w4ve.wavemotes.client.WaveMotesClient.nextTick(this::askToHelp);
		}

		// What the list is showing. Three words instead of a trick you had to be
		// told about: songs, records, and what is waiting its turn.
		int third = (PANEL - 8) / 3;
		addRenderableWidget(Button.builder(Component.translatable("wavechat.music.tab_songs"),
						b -> switchTo(View.SONGS))
				.bounds(panelX, VIEW_TOP, third, 20)
				.tooltip(net.minecraft.client.gui.components.Tooltip.create(
						Component.translatable("wavechat.music.tab_songs_hint")))
				.build()).active = view != View.SONGS;
		addRenderableWidget(Button.builder(Component.translatable("wavechat.music.tab_albums"),
						b -> switchTo(View.ALBUMS))
				.bounds(panelX + third + 4, VIEW_TOP, third, 20)
				.tooltip(net.minecraft.client.gui.components.Tooltip.create(
						Component.translatable("wavechat.music.tab_albums_hint")))
				.build()).active = view != View.ALBUMS;
		queueButton = addRenderableWidget(Button.builder(
						Component.translatable("wavechat.music.tab_queue", MusicQueue.size()),
						b -> switchTo(View.QUEUE))
				.bounds(panelX + (third + 4) * 2, VIEW_TOP, PANEL - (third + 4) * 2, 20)
				.tooltip(net.minecraft.client.gui.components.Tooltip.create(
						Component.translatable("wavechat.music.tab_queue_hint")))
				.build());
		queueButton.active = view != View.QUEUE;

		if (openAlbum != null) {
			// Three plain choices, spelled out, instead of one press that guessed.
			int wide = (PANEL - 8) / 3;
			addRenderableWidget(Button.builder(Component.translatable("wavechat.music.album_back"),
							b -> closeAlbum())
					.bounds(panelX, LIST_TOP + 28, wide, 20).build());
			addRenderableWidget(Button.builder(Component.translatable("wavechat.music.album_play"),
							b -> playWholeAlbum(false))
					.bounds(panelX + wide + 4, LIST_TOP + 28, wide, 20)
					.tooltip(net.minecraft.client.gui.components.Tooltip.create(
							Component.translatable("wavechat.music.album_play_hint")))
					.build());
			addRenderableWidget(Button.builder(Component.translatable("wavechat.music.album_queue"),
							b -> playWholeAlbum(true))
					.bounds(panelX + (wide + 4) * 2, LIST_TOP + 28, PANEL - (wide + 4) * 2, 20)
					.tooltip(net.minecraft.client.gui.components.Tooltip.create(
							Component.translatable("wavechat.music.album_queue_hint")))
					.build());
		}

		// The bottom row is what you DO with the screen, and the record button
		// belongs here and not up among the playback controls: it does not touch
		// the music, it decides where the little record is drawn.
		int placeW = Math.max(80, this.font.width(
				Component.translatable("wavechat.music.place")) + 14);
		int inviteW = 100;
		int doneW = 100;
		int rowW = placeW + inviteW + doneW + 8;
		int rowX = this.width / 2 - rowW / 2;
		addRenderableWidget(Button.builder(Component.translatable("wavechat.music.place"),
						b -> this.minecraft.setScreen(new HudPlacementScreen(this)))
				.bounds(rowX, this.height - 28, placeW, 20)
				.tooltip(net.minecraft.client.gui.components.Tooltip.create(
						Component.translatable("wavechat.music.place_tip")))
				.build());
		// Opens the list of people instead of dropping a line in the chat bar:
		// that was the part nobody found obvious. Greyed out it still says why,
		// because a dead button that does not explain itself is the same problem.
		Track playing = MusicPlayer.track();
		Button invite = addRenderableWidget(Button.builder(
						Component.translatable("wavechat.music.invite"),
						b -> this.minecraft.setScreen(new InviteScreen(this)))
				.bounds(rowX + placeW + 4, this.height - 28, inviteW, 20)
				.tooltip(net.minecraft.client.gui.components.Tooltip.create(
						Component.translatable(InviteScreen.canInvite() ? "wavechat.invite.tip"
								: playing != null && MusicPlayer.isPlaying() && playing.local()
								? "wavechat.music.local_only" : "wavechat.invite.needs_music")))
				.build());
		invite.active = InviteScreen.canInvite();
		addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
				.bounds(rowX + placeW + inviteW + 8, this.height - 28, doneW, 20).build());
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        if(engineButton!=null)engineButton.active=!searching&&!MusicService.busy();
		super.render(graphics, mouseX, mouseY, delta);
		int panelX = this.width / 2 - PANEL / 2;

		drawNowPlaying(graphics, panelX);
		if (overWith(mouseX, mouseY)) {
			setTooltipForNextRenderPass(Component.translatable("wavechat.music.with_all",
					String.join(", ", JamPresence.listeners())));
		}

		// The list. Drawn by hand rather than with widgets so scrolling a hundred
		// tracks does not mean building a hundred buttons.
		drawList(graphics, panelX, mouseX, mouseY);
		if (installProgress >= 0) {
			int y = (installButton == null ? LIST_TOP : installButton.getY()) + 24;
			graphics.fill(panelX, y, panelX + PANEL, y + 6, 0xFF2A2A33);
			graphics.fill(panelX, y, panelX + Math.round(PANEL * installProgress), y + 6,
					0xFF55CC77);
		}
		if (openAlbum != null && view == View.ALBUMS) {
			int titleX = panelX;
			String cover = coverOf(openAlbum);
			if (cover != null) {
				AlbumArt.requestSquare(cover);
				AlbumArt.pump();
				var art = AlbumArt.get(cover);
				if (art != null) {
					// Big enough to actually look at: opening a record and seeing
					// its sleeve is half of why anybody opens one.
					AlbumArt.draw(graphics, art, panelX, VIEW_TOP + 22, 28, 28);
					titleX = panelX + 32;
				}
			}
			graphics.drawString(this.font, this.font.plainSubstrByWidth(
							openAlbum.title(), PANEL - 40), titleX, VIEW_TOP + 24,
					0xFFFFDD88, false);
			graphics.drawString(this.font, this.font.plainSubstrByWidth(
							openAlbum.artist(), PANEL - 40), titleX, VIEW_TOP + 36,
					0xFF888899, false);
		}
		if (openAlbum == null && !source.getString().isEmpty() && view != View.QUEUE
				&& (!results.isEmpty() || !albums.isEmpty())) {
			// Right above the list it belongs to, and small: it is a label, not a
			// message.
			graphics.drawString(this.font, source.getString(),
					panelX + PANEL - this.font.width(source.getString()) - 2,
					VIEW_TOP + 22, 0xFF6E7A8A, false);
		}
		if (backButton != null) {
			backButton.active = MusicPlayer.canGoBack();
		}
		if (skipButton != null) {
			// Greyed when there is nothing next: a skip with an empty queue would
			// just be a stop wearing a different symbol.
			skipButton.active = MusicQueue.size() > 0;
		}
		if (pauseButton != null) {
			pauseButton.setIcon(MusicPlayer.paused() ? MusicControlButton.Icon.PLAY : MusicControlButton.Icon.PAUSE,
					MusicPlayer.paused() ? "wavechat.music.resume_tip" : "wavechat.music.pause_tip");
			pauseButton.active = MusicPlayer.isPlaying() || MusicPlayer.paused();
		}
		if (queueButton != null) {
			// The number changes on its own when a record is queued or a song ends,
			// so the label is rewritten rather than left saying what used to be true.
			queueButton.setMessage(Component.translatable("wavechat.music.tab_queue",
					MusicQueue.size()));
		}
		if (MusicPlayer.queueHeld()) {
			graphics.drawString(this.font,
					this.font.plainSubstrByWidth(Component.translatable("wavechat.music.queue_held").getString(), PANEL),
					panelX, this.height - 42, 0xFFAAAAAA, true);
		} else if (!status.getString().isEmpty()) {
			graphics.drawString(this.font,
					this.font.plainSubstrByWidth(status.getString(), PANEL),
					panelX, this.height - 42, 0xFFFFAA55, true);
		}
	}

	/** The rows under the tabs: songs found, records found, or what is next. */
	private void drawList(GuiGraphics graphics, int panelX, int mouseX, int mouseY) {
		int rows = Math.min(visibleRows(), Math.max(0, listSize() - scroll));
		if (listSize() == 0) {
			graphics.drawString(this.font, emptyLine(), panelX, listTop() + 6,
					0xFF777777, false);
			return;
		}
		for (int i = 0; i < rows; i++) {
			int index = scroll + i;
			int y = listTop() + i * ROW;
			boolean hovered = mouseX >= panelX && mouseX <= panelX + PANEL
					&& mouseY >= y && mouseY < y + ROW;
			if (hovered) {
				graphics.fill(panelX, y, panelX + PANEL, y + ROW, 0x40FFFFFF);
			}
			switch (view) {
				case ALBUMS -> {
					if (openAlbum != null) {
						Track song = albumTracks.get(index);
						String length = song.seconds() > 0 ? clock(song.seconds()) : "";
						graphics.drawString(this.font, this.font.plainSubstrByWidth(
										(index + 1) + ". " + song.title(), PANEL - 76),
								panelX + 6, y + 2, hovered ? 0xFFFFFFFF : 0xFFDDDDDD);
						if (!song.artist().isEmpty()) {
							graphics.drawString(this.font, this.font.plainSubstrByWidth(
											song.artist(), PANEL - 76),
									panelX + 14, y + 11, 0xFF888899);
						}
						graphics.drawString(this.font, length,
								panelX + PANEL - this.font.width(length) - 26, y + 6, 0xFF888899);
						drawPlus(graphics, panelX, y, mouseX, mouseY);
						break;
					}
					YouTubeSearch.Album album = albums.get(index);
					// The sleeve, when the record is one we can find one for. Drawn
					// square, because that is what a sleeve is.
					int textLeft = panelX + 6;
					String cover = coverOf(album);
					if (cover != null) {
						AlbumArt.requestSquare(cover);
						AlbumArt.pump();
						var art = AlbumArt.get(cover);
						if (art != null) {
							AlbumArt.draw(graphics, art, panelX + 3, y + 2, 18, 18);
							textLeft = panelX + 24;
						}
					}
					String count = album.songs() > 0
							? Component.translatable("wavechat.music.album_songs",
									album.songs()).getString() : "";
					graphics.drawString(this.font, this.font.plainSubstrByWidth(
									album.title(), PANEL - 96),
							textLeft, y + 2, hovered ? 0xFFFFFFFF : 0xFFDDDDDD);
					graphics.drawString(this.font, this.font.plainSubstrByWidth(
									album.artist(), PANEL - 96),
							textLeft, y + 11, 0xFF888899);
					graphics.drawString(this.font, count,
							panelX + PANEL - this.font.width(count) - 26, y + 6, 0xFF888899);
					drawPlus(graphics, panelX, y, mouseX, mouseY);
				}
				case QUEUE -> {
					List<Track> queued = MusicQueue.upcoming();
					if (index >= queued.size()) {
						// The song that was next started while this frame was being
						// drawn. Nothing to draw, and nothing to crash over.
						break;
					}
					Track waiting = queued.get(index);
					graphics.drawString(this.font, this.font.plainSubstrByWidth(
									(index + 1) + ". " + waiting.title(), PANEL - 76),
							panelX + 6, y + 2, hovered ? 0xFFFFFFFF : 0xFFDDDDDD);
					if (!waiting.artist().isEmpty()) {
						graphics.drawString(this.font, this.font.plainSubstrByWidth(
										waiting.artist(), PANEL - 76),
								panelX + 14, y + 11, 0xFF888899);
					}
					// A tick means it is already on this computer and will start the
					// instant it is asked for; the dots mean it is being fetched right
					// now. Both answer the same question ("is this going to stall?")
					// before it is asked.
					if (!hovered) {
						if (MusicPrefetch.ready(waiting.id())) {
							graphics.drawString(this.font, "✓", panelX + PANEL - 16, y + 6,
									0xFF77CC88);
						} else if (MusicPrefetch.working().equals(waiting.title())) {
							graphics.drawString(this.font, "…", panelX + PANEL - 16, y + 6,
									0xFF888899);
						}
					} else {
						// Up, down and out, only on the row under the pointer: three
						// columns of symbols down the whole list would turn a queue
						// into a control panel.
						drawQueueTool(graphics, panelX, y, QUEUE_UP, "▲",
								index > 0 ? 0xFFAABBCC : 0xFF4A4A55, mouseX, mouseY);
						drawQueueTool(graphics, panelX, y, QUEUE_DOWN, "▼",
								index < queued.size() - 1 ? 0xFFAABBCC : 0xFF4A4A55,
								mouseX, mouseY);
						drawQueueTool(graphics, panelX, y, QUEUE_DROP, "✕",
								0xFFCC7777, mouseX, mouseY);
					}
				}
				default -> {
					if (!results.isEmpty()) {
						Track option = results.get(index);
						String length = option.seconds() > 0 ? clock(option.seconds()) : "";
						graphics.drawString(this.font, this.font.plainSubstrByWidth(
										(index + 1) + ". " + option.title(), PANEL - 76),
								panelX + 6, y + 2, hovered ? 0xFFFFFFFF : 0xFFDDDDDD);
						if (!option.artist().isEmpty()) {
							graphics.drawString(this.font, this.font.plainSubstrByWidth(
											option.artist(), PANEL - 76),
									panelX + 14, y + 11, 0xFF888899);
						}
						graphics.drawString(this.font, length,
								panelX + PANEL - this.font.width(length) - 26, y + 6, 0xFF888899);
						drawPlus(graphics, panelX, y, mouseX, mouseY);
					} else {
						Path file = library.get(index);
						String name = file.getFileName().toString()
								.replaceFirst("\\.[^.]+$", "");
						graphics.drawString(this.font,
								this.font.plainSubstrByWidth(name, PANEL - 32),
								panelX + 6, y + 6, hovered ? 0xFFFFFFFF : 0xFFBBBBBB);
						drawPlus(graphics, panelX, y, mouseX, mouseY);
					}
				}
			}
		}
	}

	/** Width of the little square that queues a row. */
	private static final int PLUS = 16;

	/** Where the three queue tools sit, measured back from the right edge. */
	private static final int QUEUE_UP = 52;
	private static final int QUEUE_DOWN = 34;
	private static final int QUEUE_DROP = 16;

	/** One of the little symbols on a queue row, lit when the pointer is on it. */
	private void drawQueueTool(GuiGraphics graphics, int panelX, int y, int fromRight,
			String symbol, int colour, int mouseX, int mouseY) {
		int x = panelX + PANEL - fromRight;
		boolean over = mouseX >= x - 3 && mouseX < x + 12 && mouseY >= y && mouseY < y + ROW;
		if (over) {
			graphics.fill(x - 3, y + 3, x + 12, y + ROW - 3, 0x40FFFFFF);
		}
		graphics.drawString(this.font, symbol, x, y + 6, colour);
	}

	/** Which of the three tools the pointer is on, or 0 for none. */
	private int queueToolAt(double mouseX, int panelX) {
		int fromRight = panelX + PANEL - (int) mouseX;
		if (fromRight <= QUEUE_DROP + 3 && fromRight >= QUEUE_DROP - 12) {
			return QUEUE_DROP;
		}
		if (fromRight <= QUEUE_DOWN + 3 && fromRight >= QUEUE_DOWN - 12) {
			return QUEUE_DOWN;
		}
		if (fromRight <= QUEUE_UP + 3 && fromRight >= QUEUE_UP - 12) {
			return QUEUE_UP;
		}
		return 0;
	}

	/**
	 * The button that puts a row at the end of the queue.
	 *
	 * <p>Clicking a row plays it <b>now</b>, which is right when nothing is on
	 * and rude when something is: it threw away whatever you were listening to.
	 * The plus is the other half of that, and it is drawn on every row rather
	 * than only under the pointer because it is the half nobody would guess is
	 * there.
	 */
	private void drawPlus(GuiGraphics graphics, int panelX, int y, int mouseX, int mouseY) {
		int x = panelX + PANEL - PLUS - 4;
		int top = y + (ROW - PLUS) / 2;
		boolean over = mouseX >= x && mouseX < x + PLUS
				&& mouseY >= top && mouseY < top + PLUS;
		graphics.fill(x, top, x + PLUS, top + PLUS, over ? 0xFF3E6E7A : 0x40FFFFFF);
		graphics.drawCenteredString(this.font, "+", x + PLUS / 2, top + 4,
				over ? 0xFFFFFFFF : 0xFFAABBCC);
	}

	/** True if the pointer is on the plus of a row. */
	private boolean onPlus(double mouseX, int panelX) {
		return mouseX >= panelX + PANEL - PLUS - 4;
	}

	/**
	 * Where to find the sleeve of a record.
	 *
	 * <p>YouTube Music sends it with the answer, so there is nothing extra to
	 * ask for. A record from the music database has to be looked up in the cover
	 * archive instead, and often is not there at all.
	 */
	private static String coverOf(YouTubeSearch.Album album) {
		if (album.art() != null && !album.art().isBlank()) {
			return album.art();
		}
        if(CatalogSearch.isAlbum(album.id()))return CatalogSearch.cover(album.id());
		return MusicBrainz.cover(album.id());
	}

	/** How many rows the current tab has to show. */
	private int listSize() {
		return switch (view) {
			case ALBUMS -> openAlbum != null ? albumTracks.size() : albums.size();
			case QUEUE -> MusicQueue.size();
			default -> results.isEmpty() ? library.size() : results.size();
		};
	}

	/** What to say when the tab has nothing in it, which is never "nothing". */
	private Component emptyLine() {
		return switch (view) {
			case ALBUMS -> Component.translatable(openAlbum != null
					? (loadingAlbum ? "wavechat.music.album_opening_short"
							: "wavechat.music.album_needs_tool")
					: "wavechat.music.albums_empty");
			case QUEUE -> Component.translatable("wavechat.music.queue_empty");
			default -> Component.translatable(library.isEmpty()
					? "wavechat.music.empty" : "wavechat.music.on_this_pc");
		};
	}

	/**
	 * The card at the top: cover, title, artist and how far in it is.
	 *
	 * <p>The cover is the same one the record in the corner spins, already cut
	 * into a circle, so there is nothing extra to download for this screen.
	 */
	private void drawNowPlaying(GuiGraphics graphics, int x) {
		graphics.fill(x, CARD_TOP, x + PANEL, CARD_TOP + CARD, 0x66000000);
		Track track = MusicPlayer.track();
		if (!MusicPlayer.isPlaying() || track == null) {
			graphics.drawString(this.font, Component.translatable("wavechat.music.nothing"),
					x + 8, CARD_TOP + CARD / 2 - 4, 0xFF888888);
			return;
		}
		int textX = x + 8;
		if (track.hasArt()) {
			AlbumArt.request(track.artUrl());
			AlbumArt.pump();
			var cover = AlbumArt.get(track.artUrl());
			if (cover != null) {
				AlbumArt.draw(graphics, cover, x + 7, CARD_TOP + 7, ART, ART);
			}
			textX = x + 7 + ART + 8;
		}
		int width = x + PANEL - 8 - textX;
		graphics.drawString(this.font, this.font.plainSubstrByWidth(track.title(), width),
				textX, CARD_TOP + 10, 0xFFFFFFFF);
		// Who is listening with you, on the artist's line and to the right of it.
		// The artist gives way: knowing who is here is worth more than the end of
		// a long band name, and the whole list is one click away (Invite).
		String with = withText(width / 2);
		int withW = with.isEmpty() ? 0 : this.font.width(with);
		if (withW > 0) {
			graphics.drawString(this.font, with, x + PANEL - 8 - withW, CARD_TOP + 22, 0xFF77DD99);
		}
		if (!track.artist().isEmpty()) {
			graphics.drawString(this.font, this.font.plainSubstrByWidth(track.artist(),
							width - (withW > 0 ? withW + 8 : 0)),
					textX, CARD_TOP + 22, 0xFF9999AA);
		}
		drawBar(graphics, textX, CARD_TOP + 40, width);
		String clock = clock(MusicPlayer.position()) + " / " + clock(MusicPlayer.length());
		graphics.drawString(this.font, clock, textX, CARD_TOP + 47, 0xFF888888);
		// Where this particular song came from. A file on this computer is not
		// YouTube, and saying "YouTube" over it would be a lie by decoration.
		String where = Component.translatable(fromYouTube(track)
				? "wavechat.music.from_youtube" : "wavechat.music.from_disk").getString();
		graphics.drawString(this.font, where,
				x + PANEL - this.font.width(where) - 8, CARD_TOP + 47, 0xFF6E7A8A);
	}

	/**
	 * "with Ana, Pyra +2", as many names as fit in {@code room}. Empty when
	 * nobody else is listening, so being alone draws nothing at all.
	 */
	private String withText(int room) {
		List<String> people = JamPresence.listeners();
		if (people.isEmpty()) return "";
		for (int shown = people.size(); shown >= 1; shown--) {
			String names = String.join(", ", people.subList(0, shown))
					+ (shown < people.size() ? " +" + (people.size() - shown) : "");
			String text = Component.translatable("wavechat.music.with", names).getString();
			if (this.font.width(text) <= room || shown == 1) {
				return this.font.plainSubstrByWidth(text, room);
			}
		}
		return "";
	}

	/** The whole list on hover, for when the card only had room for some. */
	private boolean overWith(int mouseX, int mouseY) {
		Track track = MusicPlayer.track();
		if (track == null || !MusicPlayer.isPlaying() || JamPresence.listeners().isEmpty()) return false;
		int panelX = this.width / 2 - PANEL / 2;
		int textX = panelX + 8 + (track.hasArt() ? ART + 7 : 0);
		int width = panelX + PANEL - 8 - textX;
		int withW = this.font.width(withText(width / 2));
		int right = panelX + PANEL - 8;
		return mouseX >= right - withW && mouseX <= right
				&& mouseY >= CARD_TOP + 20 && mouseY < CARD_TOP + 32;
	}

	/**
	 * Whether this track came off YouTube.
	 *
	 * <p>Told apart by the shape of the id, which is eleven characters of a known
	 * alphabet for a video and a whole file path for something on this computer.
	 */
	private static boolean fromYouTube(Track track) {
		return track != null && track.id() != null
				&& track.id().matches("[A-Za-z0-9_-]{11}");
	}

	/** The progress bar, and the strip you can click to move the needle. */
	private void drawBar(GuiGraphics graphics, int x, int y, int width) {
		graphics.fill(x, y, x + width, y + 3, 0xFF3A3A44);
		int filled = Math.round(width * MusicPlayer.progress());
		graphics.fill(x, y, x + filled, y + 3, 0xFFFFFFFF);
	}

	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		int panelX = this.width / 2 - PANEL / 2;
		// Scrubbing: only where there is a track long enough to have a scale.
		Track playing = MusicPlayer.track();
		int barX = panelX + 8 + (playing != null && playing.hasArt() ? ART + 7 : 0);
		int barW = panelX + PANEL - 8 - barX;
		int barY = CARD_TOP + 40;
		if (button == 0 && MusicPlayer.length() > 0 && mouseY >= barY - 4 && mouseY <= barY + 8
				&& mouseX >= barX && mouseX <= barX + barW) {
			MusicPlayer.seekTo((mouseX - barX) / (double) barW * MusicPlayer.length());
			return true;
		}
		if (button == 0 && mouseY >= listTop() && mouseX >= panelX && mouseX <= panelX + PANEL) {
			int index = scroll + (int) ((mouseY - listTop()) / ROW);
			if (index < 0 || index >= listSize() || index - scroll >= visibleRows()) {
				return super.mouseClicked(mouseX, mouseY, button);
			}
			switch (view) {
				case ALBUMS -> {
					if (openAlbum != null) {
						// Inside a record: its songs behave like any other result.
						if (index >= albumTracks.size()) {
							return true;
						}
						if (onPlus(mouseX, panelX)) {
							queue(albumTracks.get(index));
						} else {
							choose(albumTracks.get(index));
						}
						return true;
					}
					YouTubeSearch.Album album = albums.get(index);
					if (onPlus(mouseX, panelX)) {
						// The plus still means "queue it" without opening anything,
						// for when you already know you want the whole thing.
						this.status = Component.translatable("wavechat.music.preparing");
						searching = true;
						queueAlbum(album);
					} else {
						openAlbum(album);
					}
					return true;
				}
				case QUEUE -> {
					List<Track> queued = MusicQueue.upcoming();
					if (index >= queued.size()) {
						return true;
					}
					int tool = queueToolAt(mouseX, panelX);
					if (tool == 0) {
						// Neither played nor moved yet: the release decides which.
						dragFrom = index;
						dragged = false;
						return true;
					}
					if (tool == QUEUE_DROP) {
						MusicQueue.remove(index);
					} else if (tool == QUEUE_UP || tool == QUEUE_DOWN) {
						// Moving keeps the list still and the song under the pointer,
						// so pressing ▲ three times moves one song three places
						// instead of moving three different songs once each.
						int landed = MusicQueue.move(index, tool == QUEUE_UP ? -1 : 1);
						scroll = Math.max(0, Math.min(scroll,
								Math.max(0, MusicQueue.size() - visibleRows())));
						if (landed < scroll) {
							scroll = landed;
						} else if (landed >= scroll + visibleRows()) {
							scroll = landed - visibleRows() + 1;
						}
					}
					return true;
				}
				default -> {
					if (!results.isEmpty()) {
						if (onPlus(mouseX, panelX)) {
							queue(results.get(index));
						} else {
							choose(results.get(index));
						}
					} else if (onPlus(mouseX, panelX)) {
						queueLocal(library.get(index));
					} else {
						play(library.get(index));
					}
					return true;
				}
			}
		}
		return super.mouseClicked(mouseX, mouseY, button);
	}

	@Override
	public boolean keyPressed(int key, int scancode, int modifiers) {
		// Enter searches, which is what the box invites you to do; without it the
		// only way in was the button, and typing then reaching for the mouse is the
		// kind of small friction that makes something feel unfinished.
		if ((key == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER
				|| key == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER)
				&& link != null && link.isFocused()) {
			searchNow();
			return true;
		}
		return super.keyPressed(key, scancode, modifiers);
	}

	@Override
	public boolean mouseDragged(double mouseX, double mouseY, int button,
			double deltaX, double deltaY) {
		if (dragFrom < 0 || view != View.QUEUE) {
			return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
		}
		// Dragging past the top or bottom row walks the list, so a song can be
		// moved further than one screenful without letting go.
		if (mouseY < listTop() && scroll > 0) {
			scroll--;
		} else if (mouseY > listTop() + visibleRows() * ROW
				&& scroll < Math.max(0, MusicQueue.size() - visibleRows())) {
			scroll++;
		}
		int target = scroll + (int) ((mouseY - listTop()) / ROW);
		target = Math.max(0, Math.min(MusicQueue.size() - 1, target));
		if (target != dragFrom) {
			// The row follows the pointer instead of the pointer chasing the row:
			// where it lands is where it is let go.
			dragFrom = MusicQueue.move(dragFrom, target - dragFrom);
			dragged = true;
		}
		return true;
	}

	@Override
	public boolean mouseReleased(double mouseX, double mouseY, int button) {
		if (dragFrom >= 0) {
			int released = dragFrom;
			boolean moved = dragged;
			dragFrom = -1;
			dragged = false;
			if (!moved) {
				// It never left its row: that was a click, and a click on a queued
				// song means play it now.
				List<Track> queued = MusicQueue.upcoming();
				if (released < queued.size()) {
					Track next = queued.get(released);
					MusicQueue.remove(released);
					choose(next);
				}
			}
			return true;
		}
		return super.mouseReleased(mouseX, mouseY, button);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double amountX, double amountY) {
		int max = Math.max(0, listSize() - visibleRows());
		scroll = Math.max(0, Math.min(max, scroll - (int) Math.signum(amountY)));
		return true;
	}

	/**
	 * Searches and shows what came up, instead of playing the first hit.
	 *
	 * <p>Picking the top result is right often enough to be annoying when it is
	 * not: covers, live versions and hour-long compilations all answer to the same
	 * words. A link skips the list, because there is nothing to choose.
	 */
	/** Changes what the list shows, and searches again if that is what it needs. */
	private void switchTo(View next) {
		if (view == next) {
			return;
		}
		view = next;
		lastView = next;
		openAlbum = null;
		albumTracks = List.of();
		scroll = 0;
		this.status = Component.empty();
		rebuildWidgets();
		String query = link == null ? "" : link.getValue().trim();
		if (next != View.QUEUE && query.length() >= 2) {
			// Somebody who typed "discovery", got songs and then pressed Albums
			// meant "the same words, but records". Making them press search again
			// would be asking a question they already answered.
			searchNow();
		}
	}

	private void searchNow() {
		if (link == null || MusicService.busy() || searching) {
			return;
		}
		String query = link.getValue().trim();
		if (query.length() < 2) {
			this.status = Component.translatable("wavechat.music.not_a_link");
			return;
		}
		if (VkMusicLinks.is(query)) {
			if (VkMusicLinks.target(query) == null) {
				this.status = Component.translatable("wavechat.music.vk_link_needed");
				return;
			}
			searching = true;
			openPasted(query);
			return;
		}
		if (SpotifyLinks.is(query)) {
			searching = true;
			this.status = Component.translatable("wavechat.music.reading_spotify");
			if (SpotifyLinks.isAlbum(query)) {
				openPasted(query);
			} else {
				fromSpotify(query);
			}
			return;
		}
		if (!YouTubeSearch.isSearchable(query)) {
			// A link is not a search: there is nothing to choose between, so it
			// goes straight to playing.
			this.results = List.of();
			MusicService.playLink(query, message -> this.status = message, track -> {
				if (track != null) {
					this.status = Component.empty();
					link.setValue("");
					typed = "";
				}
			});
			return;
		}
		searching = true;
		this.status = Component.translatable("wavechat.music.preparing");
		if (LocalFetch.isAlbum(query)) {
			// A pasted playlist opens like any record: its songs, and then Play,
			// Queue or just the one you wanted. It used to start playing and queue
			// the rest without asking, which is the same thing that was wrong with
			// albums before they could be opened.
			openPasted(query);
			return;
		}
		if (view == View.ALBUMS) {
			// A new search leaves whatever record was open: the results are the
			// answer to the new question, not to the old one. Rebuilt as well, or
			// that record's three buttons stay floating over the new results.
			if (openAlbum != null) {
				openAlbum = null;
				albumTracks = List.of();
				rebuildWidgets();
				searching = true;
				this.status = Component.translatable("wavechat.music.preparing");
			}
			searchAlbums(query);
			return;
		}
		CompletableFuture.runAsync(() -> {
			try {
				List<Track> found = lookFor(query);
				Minecraft.getInstance().execute(() -> {
					this.results = found;
					this.albums = List.of();
					this.scroll = 0;
					this.status = found.isEmpty()
							? Component.translatable("wavechat.music.no_results")
							: Component.translatable("wavechat.music.pick");
				});
			} catch (Exception e) {
				Minecraft.getInstance().execute(() -> this.status =
						xyz.w4ve.wavemotes.client.WaveOops.about("MUSIC", e));
			} finally {
				searching = false;
			}
		});
	}

	/**
	 * A Spotify link: its names here, its sound from somewhere that will give it.
	 *
	 * <p>Spotify hands out the good metadata and no audio, which is exactly what
	 * the music bots on Discord do with a Spotify link. Worth it because a link
	 * to a record is the record, in order, spelled right, instead of whatever a
	 * search for those words turns up.
	 */
	private void fromSpotify(String url) {
		CompletableFuture.runAsync(() -> {
			try {
				SpotifyLinks.Release release = SpotifyLinks.read(url);
				if (release == null || release.tracks().isEmpty()) {
					Minecraft.getInstance().execute(() -> {
						searching = false;
						this.status = Component.translatable("wavechat.music.no_results");
					});
					return;
				}
				this.source = Component.translatable("wavechat.music.from_spotify");
				if (release.single()) {
					// One song: looked up by name, and the five results are offered
					// the same as any search, because a name can still match several
					// things and the choice is the person's.
					String query = SpotifyLinks.query(release.tracks().get(0));
					List<Track> found = lookFor(query);
					Minecraft.getInstance().execute(() -> {
						searching = false;
						this.results = found;
						this.albums = List.of();
						this.scroll = 0;
						this.source = Component.translatable("wavechat.music.from_spotify");
						this.status = found.isEmpty()
								? Component.translatable("wavechat.music.no_results")
								: Component.translatable("wavechat.music.pick");
					});
					return;
				}
				// A record: every song is looked up as it comes up, not all at
				// once. Thirteen searches before the first note would be a minute
				// of nothing happening.
				queueFromNames(release);
			} catch (Exception e) {
				Minecraft.getInstance().execute(() -> {
					searching = false;
					this.status = xyz.w4ve.wavemotes.client.WaveOops.about("MUSIC", e);
				});
			}
		});
	}

	/**
	 * A pasted YouTube, Spotify or VK Music list, opened before playback.
	 *
	 * <p>Both already worked; what they did not do was ask. Now a link lands in
	 * the same place a searched record does, so the three buttons and the plus on
	 * each song mean the same thing whatever brought you there.
	 */
	private void openPasted(String url) {
		this.view = View.ALBUMS;
		lastView = View.ALBUMS;
		this.openAlbum = new YouTubeSearch.Album(url,
				Component.translatable("wavechat.music.pasted_list").getString(), "", 0);
		this.albumTracks = List.of();
		this.loadingAlbum = true;
		this.scroll = 0;
		this.status = Component.translatable("wavechat.music.album_opening_short");
		rebuildWidgets();
		CompletableFuture.runAsync(() -> {
			try {
				List<Track> tracks;
				String name;
				int vkTotal = 0;
				if (SpotifyLinks.is(url)) {
					SpotifyLinks.Release release = SpotifyLinks.read(url);
					tracks = release == null ? List.of() : release.tracks();
					name = release == null ? "" : release.title();
				} else if (VkMusicLinks.is(url)) {
					VkMusicLinks.Release release = VkMusicLinks.read(url);
					tracks = release.tracks();
					name = release.title();
					vkTotal = release.total();
				} else {
					tracks = LocalFetch.available()
							? LocalFetch.album(url, ALBUM_MAX) : List.of();
					name = LocalFetch.available() ? LocalFetch.albumTitle(url) : "";
				}
				List<Track> found = tracks;
				String title = name;
				int total = vkTotal;
				Minecraft.getInstance().execute(() -> {
					loadingAlbum = false;
					searching = false;
					albumTracks = found;
					if (VkMusicLinks.is(url)) this.source = Component.translatable("wavechat.music.from_vk");
					if (!title.isBlank()) {
						openAlbum = new YouTubeSearch.Album(url, title,
							VkMusicLinks.is(url) ? this.source.getString() : "", found.size());
						rebuildWidgets();
					}
					this.status = found.isEmpty()
							? Component.translatable("wavechat.music.album_needs_tool")
							: total > found.size()
								? Component.translatable("wavechat.music.vk_partial", found.size(), total)
								: Component.empty();
				});
			} catch (Exception e) {
				Minecraft.getInstance().execute(() -> {
					loadingAlbum = false;
					searching = false;
					this.status = e instanceof VkMusicLinks.UnavailableException
							? Component.translatable("wavechat.music.vk_unavailable")
							: xyz.w4ve.wavemotes.client.WaveOops.about("MUSIC", e);
				});
			}
		});
	}

	/** Looks inside a record: its songs, and what to do with them. */
	private void openAlbum(YouTubeSearch.Album album) {
		this.openAlbum = album;
		this.albumTracks = List.of();
		this.loadingAlbum = true;
		this.scroll = 0;
		this.status = Component.translatable("wavechat.music.album_opening", album.title());
		rebuildWidgets();
		CompletableFuture.runAsync(() -> {
			try {
				List<Track> tracks;
				if (YouTubeSearch.isMusicAlbum(album.id())) {
					// The artist is on the record, not repeated on every line of it.
					String by = album.artist().split("  ·  ")[0];
					List<Track> raw = YouTubeSearch.albumTracks(album.id(), ALBUM_MAX);
					tracks = new java.util.ArrayList<>();
					for (Track song : raw) {
						tracks.add(new Track(song.id(), song.title(), by, null,
								song.seconds()));
					}
                } else if(CatalogSearch.isAlbum(album.id())) {
                    tracks=CatalogSearch.tracks(album.id(),ALBUM_MAX);
				} else if (MusicBrainz.isReleaseGroup(album.id())) {
					tracks = MusicBrainz.tracks(album.id(), ALBUM_MAX);
				} else {
					tracks = LocalFetch.available()
							? LocalFetch.album(album.url(), ALBUM_MAX) : List.of();
				}
				Minecraft.getInstance().execute(() -> {
					loadingAlbum = false;
					albumTracks = tracks;
					this.status = tracks.isEmpty()
							? Component.translatable("wavechat.music.album_needs_tool")
							: Component.empty();
				});
			} catch (Exception e) {
				Minecraft.getInstance().execute(() -> {
					loadingAlbum = false;
					this.status = xyz.w4ve.wavemotes.client.WaveOops.about("MUSIC", e);
				});
			}
		});
	}

	private void closeAlbum() {
		openAlbum = null;
		albumTracks = List.of();
		scroll = 0;
		status = Component.empty();
		rebuildWidgets();
	}

	/**
	 * The whole record: on now, or waiting its turn.
	 *
	 * @param toQueue true to line it up behind what is playing instead of taking over
	 */
	private void playWholeAlbum(boolean toQueue) {
		if (albumTracks.isEmpty()) {
			return;
		}
		List<Track> tracks = albumTracks;
		if (toQueue) {
			MusicQueue.addAll(tracks);
			this.status = Component.translatable("wavechat.music.queued_album",
					tracks.size(), MusicQueue.size());
		} else {
			MusicQueue.clear();
			for (int i = 1; i < tracks.size(); i++) {
				MusicQueue.add(tracks.get(i));
			}
			this.status = Component.translatable("wavechat.music.album_added", tracks.size());
			choose(tracks.get(0));
		}
		closeAlbum();
		this.view = View.QUEUE;
		lastView = View.QUEUE;
		rebuildWidgets();
	}

	/** Finds the first song of a record, queues the rest by name. */
	private void queueFromNames(SpotifyLinks.Release release) throws Exception {
		List<Track> names = release.tracks();
		List<Track> found = lookFor(SpotifyLinks.query(names.get(0)));
		Minecraft.getInstance().execute(() -> {
			searching = false;
			this.results = List.of();
			this.albums = List.of();
			if (!MusicPlayer.isPlaying()) {
				MusicQueue.clear();
			}
			for (int i = 1; i < names.size(); i++) {
				// Kept with the Spotify name and no id: it is looked up when its
				// turn comes, which is what SpotifyQueue below is for.
				MusicQueue.add(names.get(i));
			}
			this.status = Component.translatable("wavechat.music.album_added",
					names.size());
			this.view = View.QUEUE;
			lastView = View.QUEUE;
			this.scroll = 0;
			link.setValue("");
			typed = "";
			rebuildWidgets();
			if (!found.isEmpty()) {
				choose(found.get(0));
			}
		});
	}

	/**
	 * Records that match what was typed.
	 *
	 * <p>Only YouTube's own search can do this: yt-dlp searches videos, so there
	 * is no fallback here and there is no pretending otherwise.
	 */
	private void searchAlbums(String query) {
        var selected=engine();
        if(!selected.albums){searching=false;status=Component.translatable("wavechat.music.engine.no_albums",MusicSearchOptionsScreen.label(selected));return;}
		CompletableFuture.runAsync(() -> {
			try {
				// MusicBrainz first, because it knows who made a record. A YouTube
				// playlist was made by a person, so searching "in rainbows" there
				// answers with the names of whoever built the lists instead of
				// with Radiohead.
				// YouTube Music first: it knows the artist AND hands over the songs
				// with the ids they play from, so opening a record takes half a
				// second instead of twenty and its songs start instantly. The music
				// database is the fallback, and it rate-limits hard.
				List<YouTubeSearch.Album> found;
				Component where;
                if(selected!=CatalogSearch.Engine.AUTO){found=CatalogSearch.albums(selected,query,RESULTS);where=MusicSearchOptionsScreen.label(selected);}
                else {
				try {
					found = YouTubeSearch.musicAlbums(query, RESULTS);
					where = Component.translatable("wavechat.music.from_ytmusic");
				} catch (Exception e) {
					found = List.of();
					where = Component.translatable("wavechat.music.from_ytmusic");
					WaveMotes.LOGGER.debug("[WaveChat] YouTube Music albums did not "
							+ "answer ({}); trying MusicBrainz", e.toString());
				}
				if (found.isEmpty()) {
					try {
						found = MusicBrainz.albums(query, RESULTS);
						where = Component.translatable("wavechat.music.from_musicbrainz");
					} catch (Exception e) {
						WaveMotes.LOGGER.debug("[WaveChat] MusicBrainz did not answer: {}",
								e.toString());
					}
				}
				if (found.isEmpty()) {
					found = YouTubeSearch.albums(query, RESULTS);
					where = Component.translatable("wavechat.music.from_youtube");
				}
                }
				List<YouTubeSearch.Album> results = found;
				Component label = where;
				Minecraft.getInstance().execute(() -> {
					this.source = label;
					this.albums = results;
					this.results = List.of();
					this.scroll = 0;
					this.status = results.isEmpty()
							? Component.translatable("wavechat.music.no_results")
							: Component.translatable("wavechat.music.pick_album");
				});
			} catch (Exception e) {
				Minecraft.getInstance().execute(() -> this.status =
						xyz.w4ve.wavemotes.client.WaveOops.about("MUSIC", e));
			} finally {
				searching = false;
			}
		});
	}

	/**
	 * Where the results come from, in the order that answers fastest.
	 *
	 * <p>YouTube's own search endpoint takes a few hundred milliseconds; yt-dlp
	 * takes closer to two seconds, most of it spent unpacking its own 40 MB
	 * before it looks anything up. So the quick one is asked first and yt-dlp is
	 * what catches it if YouTube ever answers something we cannot read. Whoever
	 * installed nothing at all can still search: what is on the server is a
	 * search too.
	 */
	private List<Track> lookFor(String query) throws Exception {
        var selected=engine();
        if(selected!=CatalogSearch.Engine.AUTO){this.source=MusicSearchOptionsScreen.label(selected);return CatalogSearch.songs(selected,query,RESULTS);}
		try {
			// YouTube Music first: it answers with songs, not with music videos,
			// live versions and reuploads with the swearing cut out. Those are the
			// label's own uploads, so the audio is the album audio.
			List<Track> songs = YouTubeSearch.songs(query, RESULTS);
			if (!songs.isEmpty()) {
				this.source = Component.translatable("wavechat.music.from_ytmusic");
				return songs;
			}
		} catch (Exception e) {
			WaveMotes.LOGGER.debug("[WaveChat] YouTube Music did not answer ({}); "
					+ "asking plain YouTube", e.toString());
		}
		try {
			List<Track> quick = YouTubeSearch.search(query, RESULTS);
			if (!quick.isEmpty()) {
				this.source = Component.translatable("wavechat.music.from_youtube");
				return quick;
			}
		} catch (Exception e) {
			WaveMotes.LOGGER.debug("[WaveChat] the quick search did not work ({}); "
					+ "falling back to yt-dlp", e.toString());
		}
		if (LocalFetch.available()) {
			this.source = Component.translatable("wavechat.music.from_youtube_ytdlp");
			return LocalFetch.searchMany(query, RESULTS);
		}
		this.source = Component.translatable("wavechat.music.from_server");
		return MusicService.searchServer(query, RESULTS);
	}

	/** Asks if this computer may download songs for others. Escape counts as no. */
	private void askToHelp() {
		if (this.minecraft.screen != this) {
			askedToHelp = false;
			return;
		}
		this.minecraft.setScreen(new net.minecraft.client.gui.screens.ConfirmScreen(yes -> {
			FetchRelay.answer(yes);
			this.minecraft.setScreen(this);
		}, Component.translatable("wavechat.music.help_others.title"),
				Component.translatable("wavechat.music.help_others.text")));
	}

	/** Fetches yt-dlp (or ffmpeg), after the person asked for it. */
	private void installTool(boolean ffmpeg) {
		if (ToolInstaller.running()) {
			return;
		}
		if (installButton != null) {
			installButton.active = false;
		}
		installProgress = 0;
		CompletableFuture.runAsync(() -> {
			try {
				Consumer<Component> said = message -> {
					this.status = message;
					String text = ToolInstaller.progress();
					if (text.endsWith("%")) {
						try {
							installProgress = Integer.parseInt(
									text.substring(0, text.length() - 1)) / 100.0F;
						} catch (NumberFormatException ignored) {
							// The bar simply does not move; the text still says something.
						}
					}
				};
				if (ffmpeg) ToolInstaller.installFfmpeg(said); else ToolInstaller.install(said);
				Minecraft.getInstance().execute(() -> {
					installProgress = -1;
					this.status = Component.translatable("wavechat.music.tool_ready");
					// Rebuilt so the button disappears and the box works straight away.
					this.rebuildWidgets();
				});
			} catch (Exception e) {
				Minecraft.getInstance().execute(() -> {
					installProgress = -1;
					this.status = xyz.w4ve.wavemotes.client.WaveOops.about("MUSIC", e);
					if (installButton != null) {
						installButton.active = true;
					}
				});
			}
		});
	}

	/**
	 * Puts a whole record on: the first song plays and the rest wait their turn.
	 *
	 * <p>No extra step and no list to confirm. Pasting an album link and being
	 * asked "which one of these twelve?" would be missing the point of pasting an
	 * album link.
	 */
	private void loadAlbum(String url) {
		CompletableFuture.runAsync(() -> {
			try {
				List<Track> tracks = LocalFetch.album(url, ALBUM_MAX);
				Minecraft.getInstance().execute(() -> {
					searching = false;
					if (tracks.isEmpty()) {
						this.status = Component.translatable("wavechat.music.no_results");
						return;
					}
					this.results = List.of();
					this.albums = List.of();
					MusicQueue.clear();
					for (int i = 1; i < tracks.size(); i++) {
						MusicQueue.add(tracks.get(i));
					}
					this.status = Component.translatable("wavechat.music.album_added",
							tracks.size());
					link.setValue("");
					typed = "";
					// Straight to the queue: a dozen songs just appeared somewhere,
					// and being shown where is the difference between "it worked"
					// and "I think it worked".
					this.view = View.QUEUE;
					lastView = View.QUEUE;
					this.scroll = 0;
					rebuildWidgets();
					choose(tracks.get(0));
				});
			} catch (Exception e) {
				Minecraft.getInstance().execute(() -> {
					searching = false;
					this.status = xyz.w4ve.wavemotes.client.WaveOops.about("MUSIC", e);
				});
			}
		});
	}

	private void choose(Track track) {
		MusicService.playTrack(track, message -> this.status = message, played -> {
			if (played != null) {
				this.status = Component.empty();
				this.results = List.of();
				link.setValue("");
				typed = "";
			}
		});
	}

	/**
	 * Puts a song at the end of the queue instead of on top of what is playing.
	 *
	 * <p>With nothing playing there is no queue to speak of, so it just plays:
	 * being told "added to the queue" while the room is silent is a machine
	 * following a rule instead of doing the thing you meant.
	 */
	private void queue(Track track) {
		if (!MusicPlayer.isPlaying()) {
			choose(track);
			return;
		}
		MusicQueue.add(track);
		this.status = Component.translatable("wavechat.music.queued_one",
				track.title(), MusicQueue.size());
	}

	private void queueLocal(Path file) {
		queue(MusicFiles.trackOf(file));
	}

	/** The whole record at the end of the queue, without touching what is on. */
	private void queueAlbum(YouTubeSearch.Album album) {
		CompletableFuture.runAsync(() -> {
			try {
				List<Track> tracks = LocalFetch.album(album.url(), ALBUM_MAX);
				Minecraft.getInstance().execute(() -> {
					searching = false;
					if (tracks.isEmpty()) {
						this.status = Component.translatable("wavechat.music.no_results");
						return;
					}
					if (!MusicPlayer.isPlaying()) {
						// Nothing on: the record starts, and the rest lines up.
						MusicQueue.clear();
						for (int i = 1; i < tracks.size(); i++) {
							MusicQueue.add(tracks.get(i));
						}
						choose(tracks.get(0));
					} else {
						MusicQueue.addAll(tracks);
					}
					this.status = Component.translatable("wavechat.music.queued_album",
							tracks.size(), MusicQueue.size());
					this.view = View.QUEUE;
					lastView = View.QUEUE;
					this.scroll = 0;
					rebuildWidgets();
				});
			} catch (Exception e) {
				Minecraft.getInstance().execute(() -> {
					searching = false;
					this.status = xyz.w4ve.wavemotes.client.WaveOops.about("MUSIC", e);
				});
			}
		});
	}

	private void play(Path file) {
		Track track = MusicFiles.trackOf(file);
		choose(track);
	}

	/** Where the list starts: below the install offer when there is one. */
	private int listTop() {
		int top = installButton == null ? LIST_TOP : LIST_TOP + 32;
		// Inside a record there is a row of its own above the songs, and the list
		// has to start under it rather than through it.
		return openAlbum == null ? top : top + 52;
	}

	private int visibleRows() {
		// 48 is the bottom row of buttons plus the line of status above it: the
		// list used to run underneath both on a small window.
		return Math.max(1, (this.height - 48 - listTop()) / ROW);
	}

	private static String clock(double seconds) {
		int total = (int) Math.max(0, Math.round(seconds));
		return String.format("%d:%02d", total / 60, total % 60);
	}

	@Override
	public void onClose() {
		this.minecraft.setScreen(parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
