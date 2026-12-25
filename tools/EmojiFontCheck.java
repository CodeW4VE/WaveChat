import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;

import xyz.w4ve.wavemotes.client.EmojiArt;
import xyz.w4ve.wavemotes.client.EmojiFont;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Emoji only where WaveChat asks for them (5.0.0).
 *
 * <p>The bug it guards: the Discord emoji pictures lived in minecraft:default,
 * so any ▶, ⬆ or ❤ on a sign, a scoreboard or a server message turned into a
 * coloured emoji for whoever had the mod. Checks that:
 * <ul>
 * <li>the jar leaves minecraft:default alone and carries no community emotes;</li>
 * <li>wavechat:emoji carries the pictures and ends with a reference to
 *     minecraft:default, so a whole message can go in it;</li>
 * <li>EmojiArt still finds the pictures (the Discord tab depends on it);</li>
 * <li>only on MineWave does chat move to wavechat:emoji_minewave;</li>
 * <li>EmojiFont moves default text to the emoji font, keeps a font somebody
 *     chose on purpose (the reply arrow in uniform) and keeps the rest of the
 *     style.</li>
 * </ul>
 */
public final class EmojiFontCheck {
	private static int failures;

	public static void main(String[] args) throws Exception {
		Path assets = Path.of("src/main/resources/assets");
		check("el jar no toca minecraft:default", !Files.exists(assets.resolve("minecraft/font/default.json")));
		check("el jar no trae emotes de ninguna comunidad", !Files.exists(assets.resolve("minecraft/textures/font/emote"))
				&& !Files.exists(assets.resolve("wavechat/emotes.json"))
				&& !Files.exists(assets.resolve("wavechat/font/emotes.json")));

		JsonObject emoji = read(assets.resolve("wavechat/font/emoji.json"));
		List<JsonElement> providers = new ArrayList<>();
		emoji.getAsJsonArray("providers").forEach(providers::add);
		JsonObject last = providers.get(providers.size() - 1).getAsJsonObject();
		check("wavechat:emoji termina en referencia a minecraft:default",
				"reference".equals(last.get("type").getAsString())
						&& "minecraft:default".equals(last.get("id").getAsString()));
		check("wavechat:emoji trae los dibujos (" + (providers.size() - 1) + ")", providers.size() > 1000);
		check("▶ es emoji en wavechat:emoji", emoji.toString().contains("25b6.png"));

		check("EmojiArt lee la fuente nueva (" + EmojiArt.size() + ")", EmojiArt.size() > 1000);
		check("EmojiArt cubre 😂", EmojiArt.covers("😂"));

		Component plain = Component.literal("hola ❤").withStyle(Style.EMPTY.withBold(true)
				.withInsertion("wc:test"));
		Component moved = EmojiFont.apply(plain);
		check("mensaje normal pasa a wavechat:emoji", EmojiFont.ID.equals(moved.getStyle().getFont()));
		check("conserva negrita e insertion", moved.getStyle().isBold()
				&& "wc:test".equals(moved.getStyle().getInsertion()));
		check("el texto no cambia", "hola ❤".equals(moved.getString()));

		ResourceLocation uniform = ResourceLocation.withDefaultNamespace("uniform");
		Component arrow = Component.literal("↪").withStyle(Style.EMPTY.withFont(uniform));
		check("la flecha en uniform se queda en uniform",
				uniform.equals(EmojiFont.apply(arrow).getStyle().getFont()));

		Component parent = Component.literal("a ").append(arrow).append(Component.literal(" ⬆"));
		List<ResourceLocation> fonts = new ArrayList<>();
		EmojiFont.apply(parent).getVisualOrderText().accept((i, style, cp) -> {
			fonts.add(style.getFont());
			return true;
		});
		check("los hijos sin fuente heredan wavechat:emoji y la flecha no",
				fonts.get(0).equals(EmojiFont.ID) && fonts.get(2).equals(uniform)
						&& fonts.get(fonts.size() - 1).equals(EmojiFont.ID));

		FormattedCharSequence seq = EmojiFont.apply(FormattedCharSequence.forward("x", Style.EMPTY));
		List<ResourceLocation> seqFonts = new ArrayList<>();
		seq.accept((i, style, cp) -> {
			seqFonts.add(style.getFont());
			return true;
		});
		check("FormattedCharSequence tambien", seqFonts.equals(List.of(EmojiFont.ID)));
		check("null no revienta", EmojiFont.apply((Component) null) == null);

		JsonObject chain = read(assets.resolve("wavechat/font/emoji_minewave.json"));
		List<String> refs = new ArrayList<>();
		chain.getAsJsonArray("providers").forEach(p -> refs.add(
				p.getAsJsonObject().get("type").getAsString() + ":" + p.getAsJsonObject().get("id").getAsString()));
		check("emoji_minewave solo pide wavechat:emoji",
				refs.equals(List.of("reference:wavechat:emoji")));

		java.lang.reflect.Field forced = EmojiFont.class.getDeclaredField("forced");
		forced.setAccessible(true);
		check("sin server (harness) no es MineWave", !EmojiFont.onMineWave());
		forced.set(null, Boolean.TRUE);
		Component mw = EmojiFont.apply(Component.literal("\uE006"));
		check("en MineWave el chat va a wavechat:emoji_minewave",
				EmojiFont.MINEWAVE_ID.equals(mw.getStyle().getFont()));
		check("y sigue contando como fuente de emotes (GIFs)", EmojiFont.drawsEmotes(mw.getStyle()));
		check("ya en emoji_minewave no se vuelve a tocar",
				EmojiFont.MINEWAVE_ID.equals(EmojiFont.apply(mw).getStyle().getFont()));
		check("uniform sigue en uniform en MineWave",
				uniform.equals(EmojiFont.apply(arrow).getStyle().getFont()));
		forced.set(null, Boolean.FALSE);
		check("fuera de MineWave se queda wavechat:emoji (los iconos del otro server son suyos)",
				EmojiFont.ID.equals(EmojiFont.apply(Component.literal("\uE006")).getStyle().getFont()));
		check("una fuente de otro pack no dibuja emotes",
				!EmojiFont.drawsEmotes(Style.EMPTY.withFont(ResourceLocation.fromNamespaceAndPath("rt", "x"))));
		forced.set(null, null);

		System.out.println(failures == 0 ? "TODO OK" : failures + " FALLO(S)");
		System.exit(failures == 0 ? 0 : 1);
	}

	private static JsonObject read(Path path) throws Exception {
		return JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8)).getAsJsonObject();
	}

	private static void check(String what, boolean ok) {
		System.out.println((ok ? "  OK    " : "  FALLO ") + what);
		if (!ok) {
			failures++;
		}
	}
}
