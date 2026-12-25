import xyz.w4ve.wavemotes.client.Preset;
import xyz.w4ve.wavemotes.client.hub.Hubs;

/**
 * Where updates come from (22-dic): never from the server being played on. Up to
 * 5.0.5 a hub that named its own version file decided which jar one click
 * installed. Seen in a real client too: a hub announcing 99.0.0 gets no notice.
 */
public final class UpdateSourceCheck {
	public static void main(String[] args) {
		int fails = 0;
		for (String blank : new String[] {null, "", "  "}) {
			if (!Preset.UPDATE_URL.equals(Hubs.updatesFrom(blank))) fails++;
		}
		if (!"https://mine.test/v.json".equals(Hubs.updatesFrom("https://mine.test/v.json"))) fails++;
		System.out.println(fails == 0 ? "OK" : "FALLA " + fails);
		System.exit(fails == 0 ? 0 : 1);
	}
}
