import xyz.w4ve.wavemotes.client.upload.UploadService;
import xyz.w4ve.wavemotes.client.LabeledSuggestion;
import xyz.w4ve.wavemotes.client.ExternalEmoteSuggestion;

import com.mojang.brigadier.context.StringRange;

import java.lang.reflect.Method;
import java.util.List;

/** Offline check of the JSON contract between mw-upload and the picker. */
public class DiscordChannelsCheck {
	public static void main(String[] args) throws Exception {
		Method parse = UploadService.class.getDeclaredMethod("parseDiscordChannels", String.class);
		parse.setAccessible(true);
		String json = """
				{"channels":[
				  {"id":"715689220470997053","name":"lobby-esp","category":"General Channels"},
				  {"id":"bad","name":"staff","category":"Private"},
				  {"id":"731632393315942531","name":"lobby-eng","category":"General Channels"},
				  {"id":"614944590109081629","name":"member-chat-esp","category":"Members Cave"}
				]}
				""";
		List<?> channels = (List<?>) parse.invoke(null, json);
		if (channels.size() != 3) {
			throw new AssertionError("expected 3 valid channels, got " + channels.size());
		}
		String first = channels.get(0).toString();
		if (!first.contains("lobby-esp") || !first.contains("715689220470997053")) {
			throw new AssertionError("first channel was parsed incorrectly: " + first);
		}
		System.out.println("OK: Discord channel JSON parsed and invalid IDs rejected");

		Method parseMembers = UploadService.class.getDeclaredMethod("parseDiscordMembers", String.class);
		parseMembers.setAccessible(true);
		List<?> members = (List<?>) parseMembers.invoke(null, """
				{"members":[
				  {"id":"123456789012345678","name":"pyraleft","display":"Pyra","ign":"PyraMC","mention":"Pyra"},
				  {"id":"bad","name":"intruso","display":"","ign":""}
				]}
				""");
		if (members.size() != 1 || !members.get(0).toString().contains("mention=Pyra")) {
			throw new AssertionError("Discord members were parsed incorrectly: " + members);
		}
		System.out.println("OK: Discord member JSON parsed and invalid IDs rejected");

		LabeledSuggestion labeled = new LabeledSuggestion(StringRange.between(5, 8),
				"@rod", "@divorcio (rod)", null);
		if (!labeled.getText().equals("@divorcio (rod)")
				|| !labeled.apply("hola @di").equals("hola @rod")) {
			throw new AssertionError("labeled suggestion did not separate label/insertion");
		}
		System.out.println("OK: mention popup label and inserted nickname stay separate");

		ExternalEmoteSuggestion external = new ExternalEmoteSuggestion(
				StringRange.between(0, 4), ":Men_Kissing: [dmo:11741334278472581846.png]",
				"Men_Kissing", "11741334278472581846.png", null);
		if (!external.getText().equals("   :Men_Kissing:")
				|| !external.apply(":Men").contains("[dmo:11741334278472581846.png]")
				|| !external.file().equals("11741334278472581846.png")) {
			throw new AssertionError("external emote suggestion leaked or lost its wire token");
		}
		System.out.println("OK: external emote suggestion separates thumbnail label and wire token");
	}
}
