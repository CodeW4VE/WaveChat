import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;

import xyz.w4ve.wavemotes.client.EmojiFont;
import xyz.w4ve.wavemotes.client.media.AnimatedGlyphs;

/**
 * Our emotes only, never a resource pack's icons (4.9.9).
 *
 * <p>The bug it guards: our emotes start at U+E000, the first Private Use Area
 * character, which is where every resource pack puts its own icons too. 4.9.8
 * recognised an emote by its codepoint alone, so PyraLeft's redstone pack, which
 * shows pictures next to containers and tooltips, got our animated emotes painted
 * over them (the MineWave logo, a grinning face). Checks that:
 * <ul>
 * <li>the font sheet animator only takes PNGs from our emote folders, whatever
 *     the codepoint;</li>
 * <li>chat only treats a glyph as an emote when its font is the default one or
 *     wavechat:emoji (which refers to it), not a pack's own font.</li>
 * </ul>
 */
public final class GlyphOwnerCheck {
	private static int failures;

	public static void main(String[] args) {
		check("emote del jar", AnimatedGlyphs.isEmoteFile("minecraft:font/emote/comeherekid.png"));
		check("emote descargado (pack dinamico)", AnimatedGlyphs.isEmoteFile("minecraft:font/emote_dyn/x.png"));
		check("icono de un pack en su fuente", !AnimatedGlyphs.isEmoteFile("pyrapack:font/redstone/sculk.png"));
		check("icono de un pack en minecraft:", !AnimatedGlyphs.isEmoteFile("minecraft:font/icons/redstone.png"));
		check("carpeta que solo empieza igual", !AnimatedGlyphs.isEmoteFile("minecraft:font/emoteish/x.png"));
		check("emoji de Discord no se anima en la hoja", !AnimatedGlyphs.isEmoteFile("wavechat:emoji/a9.png"));
		check("sin archivo", !AnimatedGlyphs.isEmoteFile(null));

		check("fuente por defecto dibuja emotes", EmojiFont.drawsEmotes(Style.EMPTY));
		check("wavechat:emoji dibuja emotes", EmojiFont.drawsEmotes(EmojiFont.style(Style.EMPTY)));
		check("la fuente de un pack no", !EmojiFont.drawsEmotes(
				Style.EMPTY.withFont(ResourceLocation.fromNamespaceAndPath("pyrapack", "icons"))));
		check("uniform tampoco", !EmojiFont.drawsEmotes(
				Style.EMPTY.withFont(ResourceLocation.withDefaultNamespace("uniform"))));

		if (failures > 0) {
			System.out.println(failures + " FALLOS");
			System.exit(1);
		}
		System.out.println("GlyphOwnerCheck OK");
	}

	private static void check(String what, boolean ok) {
		System.out.println((ok ? "ok    " : "FALLA ") + what);
		if (!ok) {
			failures++;
		}
	}
}
