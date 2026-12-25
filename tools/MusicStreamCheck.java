import xyz.w4ve.wavemotes.client.music.MusicStream;

import java.io.FileInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;

/**
 * Music playing for real, without opening the game.
 *
 * <p>This one is not a list of OKs to skim: <b>it makes noise</b>. What the ear
 * has to confirm is that the track sounds clean, that the one joining halfway in
 * lands where it says, and that stop is instant.
 *
 * <pre>java MusicStreamCheck &lt;track.ogg&gt;</pre>
 */
public class MusicStreamCheck {
	static int fails = 0;

	static void check(String what, Object got, Object expected) {
		boolean ok = String.valueOf(got).equals(String.valueOf(expected));
		if (!ok) fails++;
		System.out.println((ok ? "  OK    " : "  FALLA ") + what + ": " + got
				+ (ok ? "" : " (esperaba " + expected + ")"));
	}

	static void near(String what, double got, double expected, double slack) {
		boolean ok = Math.abs(got - expected) <= slack;
		if (!ok) fails++;
		System.out.printf("%s%s: %.2f (esperaba %.2f ±%.2f)%n",
				ok ? "  OK    " : "  FALLA ", what, got, expected, slack);
	}

	public static void main(String[] args) throws Exception {
		if (args.length < 1) {
			System.out.println("uso: MusicStreamCheck <track.ogg>");
			System.exit(2);
		}
		Path track = Path.of(args[0]);
		Callable<java.io.InputStream> source = () -> new FileInputStream(track.toFile());
		System.out.println("pista: " + track.getFileName() + " ("
				+ Files.size(track) / 1024 + " KB)\n");

		System.out.println("-- suena desde el principio (4 s) --");
		// Against the session clock, which is the only one that matters: being half a
		// second behind everybody is exactly the bug this measures.
		long begin = System.currentTimeMillis();
		MusicStream first = MusicStream.playSession(source, begin, 0.6F);
		Thread.sleep(4000);
		double heard = first.positionSeconds();
		double clock = (System.currentTimeMillis() - begin) / 1000.0;
		String error = first.error();
		first.stop();
		check("sin errores", error, null);
		near("la aguja va con el reloj de la sesion", heard, clock, 0.15);

		System.out.println("\n-- parar es inmediato --");
		MusicStream second = MusicStream.play(source, 0, 0.6F);
		Thread.sleep(1200);
		long stopAt = System.nanoTime();
		second.stop();
		double stopMs = (System.nanoTime() - stopAt) / 1_000_000.0;
		near("stop() no se queda pensando (ms)", stopMs, 0.0, 60.0);
		check("y deja de sonar", second.isPlaying(), false);

		System.out.println("\n-- entrar a mitad, que es lo que hace falta para escuchar juntos --");
		long joinAt = System.nanoTime();
		MusicStream late = MusicStream.play(source, 60.0, 0.6F);
		// The needle only moves once the card is actually playing.
		while (late.positionSeconds() <= 60.0 && (System.nanoTime() - joinAt) < 5_000_000_000L) {
			Thread.sleep(5);
		}
		double joinMs = (System.nanoTime() - joinAt) / 1_000_000.0;
		System.out.printf("  saltar al minuto costo %.0f ms%n", joinMs);
		if (joinMs > 1500) {
			fails++;
			System.out.println("  FALLA tarda demasiado en entrar: se notaria al unirse");
		}
		Thread.sleep(3000);
		near("y suena desde donde dijo", late.positionSeconds(), 63.0, 0.6);
		check("sin errores al saltar", late.error(), null);
		late.stop();

		System.out.println("\n-- dos oyentes de la misma sesion --");
		// This is the real question: two people who joined at different moments have
		// to be hearing the same second. Both are told the same reference instant.
		long startedAtEpoch = System.currentTimeMillis() - 30_000;
		MusicStream a = MusicStream.playSession(source, startedAtEpoch, 0.35F);
		Thread.sleep(1500);
		MusicStream b = MusicStream.playSession(source, startedAtEpoch, 0.35F);
		Thread.sleep(2500);
		double drift = Math.abs(a.positionSeconds() - b.positionSeconds());
		near("y los dos donde toca", a.positionSeconds(),
				(System.currentTimeMillis() - startedAtEpoch) / 1000.0, 0.2);
		System.out.printf("  desfase entre los dos: %.0f ms%n", drift * 1000);
		if (drift > 0.35) {
			fails++;
			System.out.println("  FALLA se oiria como un eco");
		}
		a.stop();
		b.stop();

		System.out.println("\n-- volumen --");
		MusicStream quiet = MusicStream.play(source, 0, 0.0F);
		Thread.sleep(600);
		check("a cero no revienta", quiet.error(), null);
		quiet.setVolume(2.0F);
		check("y no se pasa de uno", quiet.volume(), 1.0F);
		quiet.stop();

		System.out.println("\n-- un archivo que no es audio --");
		MusicStream broken = MusicStream.play(
				() -> new java.io.ByteArrayInputStream("no soy un ogg".getBytes()), 0, 0.5F);
		broken.await(3000);
		check("falla con motivo, no en silencio", broken.error() != null, true);
		System.out.println("          dice: " + broken.error());

		System.out.println(fails == 0 ? "\nTODO OK" : "\n" + fails + " FALLAN");
		if (fails > 0) System.exit(1);
	}
}
