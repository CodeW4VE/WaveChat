import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.impl.launch.knot.Knot;

/** Runs checks inside Fabric's transformer: {@code java PickerSearchLauncher <harness> [Check...]} (default PickerSearchCheck). */
public final class PickerSearchLauncher {
	public static void main(String[] args) throws Exception {
		Path scratch = Files.createTempDirectory(Path.of("..").toAbsolutePath().normalize(), "picker-check-");
		System.setProperty("fabric.development", "true");
		System.setProperty("fabric.gameVersion", "1.21");
		System.setProperty("java.awt.headless", "true");
		var knot = new Knot(EnvType.CLIENT);
		var loader = knot.init(new String[]{"--gameDir", scratch.toString(), "--version", "1.21"});
		knot.addToClassPath(Path.of(args[0]).toAbsolutePath().normalize());
		// Any other check that needs the real mixins can ride along: list it after the harness.
		String[] checks = args.length > 1
				? java.util.Arrays.copyOfRange(args, 1, args.length) : new String[]{"PickerSearchCheck"};
		for (String check : checks) {
			Class.forName(check, true, loader).getMethod("main", String[].class)
					.invoke(null, (Object) new String[0]);
		}
	}
}
