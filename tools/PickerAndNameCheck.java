import xyz.w4ve.wavemotes.client.EmoteCatalog;
import xyz.w4ve.wavemotes.client.music.MusicService;
import xyz.w4ve.wavemotes.client.music.Track;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Two bugs from 8-dec-2026, both seen in the game by TVTvirus.
 *
 * <p><b>The picker missing emotes.</b> It asked for the autocomplete list, which
 * stops at 100: with 148 emotes everything from :RIZZ: on could not be picked.
 * Reproduced with made-up dynamic emotes so it does not depend on the manifest.
 *
 * <p><b>"Thunderstruck" in a jam that was playing Re-Education.</b> The name was
 * looked up by searching YouTube Music for the bare id: "dC-yOpsiY4A" reads as
 * AC/DC. This half goes to the network on purpose: the bug lives in what YouTube
 * answers, and a fake answer would only prove the fake.
 */
public class PickerAndNameCheck {
	static int fails = 0;

	static void check(String what, Object got, Object expected) {
		boolean ok = String.valueOf(got).equals(String.valueOf(expected));
		if (!ok) fails++;
		System.out.println((ok ? "  OK    " : "  FALLA ") + what + ": " + got
				+ (ok ? "" : " (esperaba " + expected + ")"));
	}

	public static void main(String[] args) throws Exception {
		// WaveMotesConfig needs a config dir: a scratch one, like ChatTimelineCheck.
		var scratch = java.nio.file.Files.createTempDirectory("picker-check-");
		var loader = net.fabricmc.loader.impl.FabricLoaderImpl.INSTANCE;
		for (String field : new String[]{"configDir", "gameDir"}) {
			var f = loader.getClass().getDeclaredField(field);
			f.setAccessible(true);
			f.set(loader, scratch);
		}
		System.out.println("== selector de emotes");
		EmoteCatalog.load();
		Map<String, Integer> dynamic = new LinkedHashMap<>();
		for (int i = 0; i < 80; i++) {
			dynamic.put("zzpickercheck" + i, 0xF0000 + i);
		}
		EmoteCatalog.mergeDynamic(dynamic);
		int total = EmoteCatalog.builtinNames().size();
		List<EmoteCatalog.Entry> popup = EmoteCatalog.matching("");
		List<EmoteCatalog.Entry> picker = EmoteCatalog.matching("", Integer.MAX_VALUE);
		System.out.println("  catalogo: " + total + " emotes propios");
		check("el popup de ':' sigue con tope", popup.size() <= 100, true);
		check("el selector los trae todos", picker.size() >= total, true);
		check("el ultimo alfabetico esta en el selector",
				picker.stream().anyMatch(e -> e.name().equals("zzpickercheck79")), true);
		check("y no en el popup (el tope sigue ahi)",
				popup.stream().anyMatch(e -> e.name().equals("zzpickercheck79")), false);

		System.out.println("== nombre de la pista en una jam (con red)");
		String id = "dC-yOpsiY4A";
		Track named = new Track(id, "Re-Education (Through Labor)", "Rise Against", null, 0);
		check("un titulo que ya llego no se toca",
				MusicService.withName(named).title(), "Re-Education (Through Labor)");
		Track bare = new Track(id, id, "", null, 0);
		String looked = MusicService.withName(bare).title();
		check("sin titulo no sale AC/DC", looked.contains("Thunderstruck"), false);
		check("sin titulo sale el de ese video (o se queda el id)",
				looked.contains("Education") || looked.equals(id), true);
		System.out.println("  nombre encontrado: " + looked);

		System.out.println(fails == 0 ? "TODO OK" : fails + " FALLA(S)");
		System.exit(fails == 0 ? 0 : 1);
	}
}
