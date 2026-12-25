package xyz.w4ve.wavemotes.client.media;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

import xyz.w4ve.wavemotes.client.WaveMotesConfig;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Animated emotes inside a chat line.
 *
 * <p>The emote travels through chat as a single character (its PUA glyph), and
 * the font paints it with the PNG of the first frame: that is why they used to
 * look frozen. Here we keep, for the ones the manifest marks as animated, the
 * name of their GIF; when the line is drawn the text is split into pieces, the
 * glyph is skipped and the current frame is painted in its gap.
 *
 * <p>The glyph is skipped instead of painted over on purpose: if the GIF frame
 * has transparent areas, drawing on top would leave the first frame peeking
 * through underneath.
 */
public final class AnimatedEmotes {
	private AnimatedEmotes() {}
	private static final MediaStore.Source SAVED_EMOTE_SOURCE = new MediaStore.Source(
			"https://cdn.discordapp.com/emojis/", "saved-emotes", 64);

	/** emote codepoint -> GIF file published alongside the manifest. */
	private static final Map<Integer, String> GIFS = new ConcurrentHashMap<>();
	/** Base de descarga, deducida del manifest (…/v1/emotes/). */
	private static volatile String baseUrl = "";

	/**
	 * A piece of a line: either text or an emote. The ones from the manifest are
	 * recognised by their codepoint; the ones from OTHER Discord servers have no
	 * glyph of their own, so they travel as a gap with the file hidden in the
	 * Style and that is where we have to look. Hence the {@code external}: it says
	 * which folder the file comes from.
	 */
	private record Piece(FormattedCharSequence text, String gif, int width, boolean external) {}

	public static void clear() {
		GIFS.clear();
	}

	/** Called by the sync when it reads the manifest. */
	public static void register(int codepoint, String gifFile) {
		if (gifFile != null && !gifFile.isEmpty()) {
			GIFS.put(codepoint, gifFile);
		}
	}

	public static void setBaseUrl(String manifestUrl) {
		int cut = manifestUrl.lastIndexOf('/');
		baseUrl = cut >= 0 ? manifestUrl.substring(0, cut + 1) : manifestUrl;
	}

	/** The GIF of a manifest emote, or null if it is a still one. */
	public static String gifOf(int codepoint) {
		return GIFS.get(codepoint);
	}

	/** Where the manifest GIFs are downloaded from (and cached on disk). */
	public static MediaStore.Source emoteSource() {
		return new MediaStore.Source(baseUrl, MediaStore.EMOTE_DIR, EMOTE_MAX_PIXELS);
	}

	public static int size() {
		return GIFS.size();
	}

	private static boolean enabled() {
		WaveMotesConfig cfg = WaveMotesConfig.get();
		// External emotes depend neither on the manifest nor on its base: they go
		// down the same path as the chat images.
		return (cfg.animatedEmotesEnabled && !GIFS.isEmpty() && !baseUrl.isEmpty())
				|| cfg.chatMediaEnabled;
	}

	/**
	 * Draws the line with the animated emotes moving. Returns the width drawn, or
	 * {@code -1} if the line carries none and chat had better draw it as usual.
	 */
	public static int draw(GuiGraphics graphics, Font font, FormattedCharSequence line,
			int x, int y, int color) {
        return drawIntroduced(graphics,font,line,x,y,color,1);
    }

    /** Smooth entry is confined to each glyph; text positions stay fixed. */
    public static int drawIntroduced(GuiGraphics graphics,Font font,FormattedCharSequence line,
            int x,int y,int color,float progress) {
        progress=Math.max(0,Math.min(1,progress));
        if (!enabled() && progress>=1) return -1;
        List<Piece> pieces = split(font, line,progress<1);
		if (pieces == null) {
			return -1;
		}
		int cx = x;
		for (Piece p : pieces) {
			if (p.gif() == null) {
				cx = graphics.drawString(font, p.text(), cx, y, color);
			} else {
				// GuiGraphics text is queued, while the bitmap is drawn immediately with
				// BufferUploader. Flushing first stops both paths from sharing an open
				// buffer (and the GL_INVALID_OPERATION that made saved external emotes
				// disappear).

				graphics.pose().pushPose();
                try {
                    float scale=0.82F+0.18F*progress;
                    graphics.pose().translate(cx+p.width()/2F,y+5,0);
                    graphics.pose().scale(scale,scale,1);
                    int alpha=(color>>>24)&255;if(alpha==0)alpha=255;
                    int faded=((int)(alpha*(0.35F+0.65F*progress))<<24)|(color&0xFFFFFF);
                    if(p.gif().isEmpty())graphics.drawString(font,p.text(),-p.width()/2,-5,faded);
                    else drawEmote(graphics,p,-p.width()/2,-5,faded);
                } finally {graphics.pose().popPose();}
				cx += p.width();
			}
		}
		return cx;
	}

	/**
	 * Splits the line into pieces. Returns null if there is no animated emote,
	 * which is the normal case: that way chat carries on down the vanilla path.
	 */
	private static List<Piece> split(Font font, FormattedCharSequence line,boolean introduce) {
		List<Piece> pieces = new ArrayList<>();
		List<Glyph> buffer = new ArrayList<>();
		boolean[] any = {false};
		// An external emote takes up SEVERAL characters (the gap), all with the same
		// mark: they are gathered into a single piece instead of drawing it four times.
		String[] pending = {null};
		int[] pendingWidth = {0};
		line.accept((index, style, codePoint) -> {
			String external = externalOf(style);
			if (external != null) {
				if (!external.equals(pending[0])) {
					flushExternal(pieces, pending, pendingWidth);
					flush(font, pieces, buffer);
					pending[0] = external;
				}
				pendingWidth[0] += font.width(of(List.of(new Glyph(style, codePoint))));
				any[0] = true;
				return true;
			}
			flushExternal(pieces, pending, pendingWidth);

			// Only glyphs from the font our emotes live in: a server or pack that
			// draws its own icon on the same codepoint in its own font keeps it.
			boolean emoteFont = xyz.w4ve.wavemotes.client.EmojiFont.drawsEmotes(style);
			String gif = emoteFont && WaveMotesConfig.get().animatedEmotesEnabled?GIFS.get(codePoint):null;
            boolean staticEmote=emoteFont && introduce && Character.getType(codePoint)==Character.PRIVATE_USE;
			if (gif == null && !staticEmote) {
				buffer.add(new Glyph(style, codePoint));
			} else {
				any[0] = true;
				flush(font, pieces, buffer);
				FormattedCharSequence one = of(List.of(new Glyph(style, codePoint)));
				pieces.add(new Piece(staticEmote&&gif==null?one:null, gif==null?"":gif, font.width(one), false));
			}
			return true;
		});
		flushExternal(pieces, pending, pendingWidth);
		if (!any[0]) {
			return null;
		}
		flush(font, pieces, buffer);
		return pieces;
	}

	private record Glyph(Style style, int codePoint) {}

	/** The external emote file hidden in the style, or null. */
	private static String externalOf(Style style) {
		return ChatMedia.externalRenderKey(style);
	}

	private static void flushExternal(List<Piece> pieces, String[] pending, int[] width) {
		if (pending[0] != null) {
			pieces.add(new Piece(null, pending[0], width[0], true));
			pending[0] = null;
			width[0] = 0;
		}
	}

	private static void flush(Font font, List<Piece> pieces, List<Glyph> buffer) {
		if (buffer.isEmpty()) {
			return;
		}
		FormattedCharSequence seq = of(List.copyOf(buffer));
		pieces.add(new Piece(seq, null, font.width(seq), false));
		buffer.clear();
	}

	/** Rebuilds a piece of an already "flattened" line (styles included). */
	private static FormattedCharSequence of(List<Glyph> glyphs) {
		return sink -> {
			for (int i = 0; i < glyphs.size(); i++) {
				Glyph g = glyphs.get(i);
				if (!sink.accept(i, g.style(), g.codePoint())) {
					return false;
				}
			}
			return true;
		};
	}

	/**
	 * Paints the current frame in the glyph gap. While the GIF is downloading
	 * nothing is drawn: better a gap for half a second than a flicker.
	 */
	private static void drawEmote(GuiGraphics graphics, Piece p, int x, int y, int color) {
		String externalFile = p.external() && p.gif().contains("/")
				? p.gif().substring(p.gif().indexOf('/') + 1) : p.gif();
		boolean discord = p.external() && p.gif().startsWith("discord/");
		MediaStore.Entry entry = p.external()
				? discord
						? MediaStore.get(externalFile, SAVED_EMOTE_SOURCE)
						: MediaStore.get(externalFile)
				: MediaStore.get(p.gif(),
						new MediaStore.Source(baseUrl, MediaStore.EMOTE_DIR, EMOTE_MAX_PIXELS));
		if (entry.state() != MediaStore.Entry.State.READY || entry.asset() == null) {
			return;
		}
		MediaAsset asset = entry.asset();
		int w = Math.max(1, p.width());
		int h;
		if (p.external()) {
			// The gap of an external emote is four spaces (16 px), more than a pack
			// emote measures (14). If the height came out of that width, the face
			// would end up bigger than the rest and hanging below the line. The
			// height is pinned to the pack one and the width follows from it.
			h = GLYPH_HEIGHT;
			int natural = Math.max(1, Math.round(h * (float) asset.frameWidth() / asset.frameHeight()));
			int drawn = Math.min(w, natural);
			x += (w - drawn) / 2;
			w = drawn;
		} else {
			// Height proportional to the width the font already reserved, so a wide
			// emote does not get stretched.
			h = Math.max(1, Math.round(w * (float) asset.frameHeight() / asset.frameWidth()));
		}
		// Aligned with the glyph we are replacing: the font draws it from
		// `y + 8 - ASCENT` with height HEIGHT, that is, centred on y+5. Getting
		// this right is what stops the emote from "jumping" when it starts moving.
		// The font bitmap raster ends up one pixel higher than the theoretical
		// centre. The screenshot comparing the same `hehe` as glyph and as external
		// measures it: 14x14 in both, but the external one was 1 px low.
		int center = p.external() ? EXTERNAL_GLYPH_CENTER : GLYPH_CENTER;
		int top = y + center - h / 2;
		// Font takes both ARGB and the 24-bit RGB that EditBox uses. In that
		// second case the high byte is 0, but Minecraft normalises it to opaque;
		// using it literally leaves the GIF properly loaded and still painted
		// fully transparent inside the input bar.
		int packedAlpha = (color >>> 24) & 0xFF;
		float alpha = (packedAlpha == 0 ? 255 : packedAlpha) / 255.0F;
		asset.setBlur(w < asset.frameWidth());
		graphics.flush();
        ChatMediaRenderer.drawWhole(graphics, asset, x, top, w, h, alpha, true);
	}

	/** Miniatura proporcional para selectores y filas de autocompletado. */
	public static boolean drawSavedThumbnail(GuiGraphics graphics, String file,
			int x, int y, int width, int height) {
		if (file == null || !file.matches("[0-9]{1,20}\\.(?:png|gif)")) {
			return false;
		}
		MediaStore.Entry entry = MediaStore.get(file, SAVED_EMOTE_SOURCE);
		MediaAsset asset = entry.asset();
		if (entry.state() != MediaStore.Entry.State.READY || asset == null) {
			return false;
		}
		float scale = Math.min(width / (float) asset.frameWidth(),
				height / (float) asset.frameHeight());
		int drawnW = Math.max(1, Math.round(asset.frameWidth() * scale));
		int drawnH = Math.max(1, Math.round(asset.frameHeight() * scale));
		asset.setBlur(drawnW < asset.frameWidth() || drawnH < asset.frameHeight());
		ChatMediaRenderer.drawWhole(graphics, asset,
				x + (width - drawnW) / 2, y + (height - drawnH) / 2,
				drawnW, drawnH, 1.0F, true);
		return true;
	}

	/** Emotes are drawn one line tall: 64 px of source is more than enough. */
	private static final int EMOTE_MAX_PIXELS = 64;

	/**
	 * Vertical centre of the emote glyph relative to the text Y. It comes from the
	 * ascent/height pair of the emote font (10 and 14, see EmoteSync):
	 * {@code (8 - 10) + 14 / 2 = 5}.
	 */
	private static final int GLYPH_CENTER = 5;
	private static final int EXTERNAL_GLYPH_CENTER = 4;

	/** Height of a pack emote (EmoteSync.HEIGHT). External ones are matched to it. */
	private static final int GLYPH_HEIGHT = 14;
}
