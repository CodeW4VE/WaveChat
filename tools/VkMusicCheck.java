import xyz.w4ve.wavemotes.client.music.VkMusicLinks;
import java.nio.file.Files;
import java.nio.file.Path;

/** URL routing, privacy failures, ordering and an optional live public playlist. */
public final class VkMusicCheck {
	public static void main(String[] args) throws Exception {
		var link = VkMusicLinks.target("https://vk.com/music/playlist/-21034152_61_af52d8460376ab55ec");
		require(link != null && link.owner().equals("-21034152") && link.playlist().equals("61")
				&& link.accessHash().equals("af52d8460376ab55ec"), "canonical playlist");
		require(link.equals(VkMusicLinks.target("https://m.vk.ru/audio_playlist-21034152_61_af52d8460376ab55ec")), "legacy link");
		require(link.equals(VkMusicLinks.target("https://vk.com/music?z=audio_playlist-21034152_61%2Faf52d8460376ab55ec")), "encoded link");
		require(VkMusicLinks.target("https://vk.ru/music/album/-20001_123_abc") != null, "album link");
		require(VkMusicLinks.target("https://m.vk.com/audio?act=audio_playlist-21034152_61") != null, "mobile query");
		for (String bad : new String[]{"https://vk.com.evil.test/music/playlist/1_2", "https://evil.test/vk.com/music/playlist/1_2",
				"https://vk.com@evil.test/music/playlist/1_2", "file:///vk.com/music/playlist/1_2", "not a URL"}) {
			require(!VkMusicLinks.is(bad) && VkMusicLinks.target(bad) == null, "reject unrelated URL");
		}
		require(VkMusicLinks.is("https://vk.com/music") && VkMusicLinks.target("https://vk.com/music") == null,
				"VK library is not a public playlist");
		String page = """
			{"payload":[0,[{"title":"Metal &amp; more","totalCount":3,"list":[
			[1,42,"","Seek &amp; Destroy","Metallica",415],
			[2,42,"","Песня &#x26; Song","Артист",120],
			[1,42,"","Seek &amp; Destroy","Metallica",415]]}]]}
			""";
		var release = VkMusicLinks.parse(page);
		require(release.title().equals("Metal & more") && release.tracks().size() == 3, "metadata and count");
		require(release.tracks().get(0).title().equals("Seek & Destroy"), "HTML entities");
		require(release.tracks().get(1).title().equals("Песня & Song"), "Unicode titles");
		require(release.tracks().get(2).equals(release.tracks().get(0)), "order and intentional repeats");
		require(release.tracks().stream().allMatch(t -> t.id().isEmpty()), "VK IDs never enter YouTube cache");
		require(VkMusicLinks.parse(page.replace("\"totalCount\":3", "\"totalCount\":100")).partial(), "partial import is visible");
		for (String denied : new String[]{"<html>Sign in</html>", "{}", "{\"payload\":[3,[]]}", "{\"payload\":[0,[{}]]}"}) {
			try { VkMusicLinks.parse(denied); throw new AssertionError("private/error response accepted"); }
			catch (VkMusicLinks.UnavailableException expected) {}
		}
		System.out.println("VK Music: URL routing, metadata, privacy failures and order OK");
		if (args.length > 0) {
			var captured = VkMusicLinks.parse(Files.readString(Path.of(args[0])));
			require(captured.tracks().size() == 10 && !captured.partial(), "all ten captured tracks");
			require(captured.tracks().stream().allMatch(t -> t.artist().equals("Metallica")), "captured artists");
			System.out.println("Captured VK response: " + captured.title() + ", " + captured.tracks().size() + " tracks OK");
		}
		if (args.length > 1) {
			var live = VkMusicLinks.read(args[1]);
			require(live.tracks().size() == 10 && !live.partial(), "complete live public playlist");
			require(live.tracks().get(0).title().equals("Seek & Destroy (Remastered)"), "live order and title");
			System.out.println("Live VK via WaveHttp: " + live.title() + ", all " + live.tracks().size() + " tracks OK");
		}
	}
	private static void require(boolean value, String message) {
		if (!value) throw new AssertionError(message);
	}
}
