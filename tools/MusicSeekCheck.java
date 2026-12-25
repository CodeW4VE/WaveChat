import xyz.w4ve.wavemotes.client.music.MusicPlayer;
import xyz.w4ve.wavemotes.client.music.MusicStream;

import java.io.FileInputStream;
import java.nio.file.Path;
import java.util.concurrent.Callable;

/**
 * Scrubbing, which is the thing Discord does not really give you.
 *
 * <p>Two questions here, and both are about the ear. How long the needle takes
 * to land, because a jump that costs a second feels broken; and whether a seek
 * made by one person leaves everybody else in step, because a session seek is
 * only worth having if it does not turn into an echo.
 *
 * <pre>java MusicSeekCheck &lt;track.ogg&gt; [duracion]</pre>
 */
public class MusicSeekCheck {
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

	/**
	 * Waits until sound really comes out, which is NOT when the position moves:
	 * the position answers the session clock straight away so the progress bar
	 * does not flicker, and timing against it would report a cheerful 0 ms for a
	 * jump that actually takes a third of a second.
	 */
	static double waitForSound(long timeoutMs) throws InterruptedException {
		long begin = System.nanoTime();
		while (!MusicPlayer.isSounding()
				&& (System.nanoTime() - begin) / 1_000_000 < timeoutMs) {
			Thread.sleep(2);
		}
		return (System.nanoTime() - begin) / 1_000_000.0;
	}

	public static void main(String[] args) throws Exception {
		if (args.length < 1) {
			System.out.println("uso: MusicSeekCheck <track.ogg> [duracion]");
			System.exit(2);
		}
		Path track = Path.of(args[0]);
		double length = args.length > 1 ? Double.parseDouble(args[1]) : 115.0;
		Callable<java.io.InputStream> source = () -> new FileInputStream(track.toFile());

		System.out.println("-- empieza por el principio, no un segundo mas alla --");
		// The bug this catches: play used to chase the session clock, and opening
		// the sound card takes about a second, so the needle landed a second in and
		// the opening of every track was simply lost.
		MusicPlayer.start(source, System.currentTimeMillis(), length);
		waitForSound(4000);
		near("arranca en el 0, no en el 1", MusicPlayer.position(), 0.15, 0.35);

		System.out.println("\n-- adelantar y volver --");
		MusicPlayer.start(source, System.currentTimeMillis(), length);
		Thread.sleep(1500);
		MusicPlayer.seekTo(30.0);
		waitForSound(3000);
		Thread.sleep(1200);
		near("adelantar al 0:30", MusicPlayer.position(), 31.2, 0.6);
		MusicPlayer.nudge(-MusicPlayer.NUDGE_SECONDS);
		waitForSound(3000);
		Thread.sleep(800);
		near("y diez segundos atras", MusicPlayer.position(), 22.0, 1.0);
		check("sin errores", MusicPlayer.error(), null);

		System.out.println("\n-- cuanto cuesta mover la aguja --");
		double worst = 0;
		for (double target : new double[] {5, 20, 45, 90}) {
			MusicPlayer.seekTo(target);
			double cost = waitForSound(4000);
			worst = Math.max(worst, cost);
			System.out.printf("  saltar al %d:%02d costo %.0f ms%n",
					(int) target / 60, (int) target % 60, cost);
		}
		if (worst > 800) {
			fails++;
			System.out.println("  FALLA el salto se nota demasiado");
		}

		System.out.println("\n-- no se puede pasar del final --");
		MusicPlayer.seekTo(length + 60);
		Thread.sleep(400);
		boolean inside = MusicPlayer.position() <= length;
		check("la aguja se queda dentro de la pista", inside, true);
		near("progreso al final", MusicPlayer.progress(), 1.0, 0.02);
		MusicPlayer.stop();
		check("y parar deja de sonar", MusicPlayer.isPlaying(), false);

		System.out.println("\n-- un seek de uno es el seek de todos --");
		// The one who scrubs gets a new reference instant; that number is the whole
		// message. The other listener applies it and both are on the same second.
		long started = System.currentTimeMillis() - 20_000;
		MusicPlayer.start(source, started, length);
		MusicStream other = MusicStream.playSession(source, started, 0.3F);
		Thread.sleep(1500);
		MusicPlayer.seekTo(75.0);
		waitForSound(4000);
		// The reference is asked for AFTER the sound is out. Asking before means
		// asking about a needle that has not landed yet, and that is exactly the
		// half second the others used to end up ahead by.
		long reference = MusicPlayer.sessionEpoch();
		MusicStream followed = MusicStream.playSession(source, reference, 0.3F);
		other.stop();
		Thread.sleep(1500);
		double drift = Math.abs(MusicPlayer.position() - followed.positionSeconds());
		System.out.printf("  desfase tras el salto: %.0f ms%n", drift * 1000);
		if (drift > 0.2) {
			fails++;
			System.out.println("  FALLA se oiria como un eco");
		}
		near("y los dos en el 1:15 y pico", MusicPlayer.position(), 76.5, 1.0);
		followed.stop();
		MusicPlayer.stop();

		System.out.println(fails == 0 ? "\nTODO OK" : "\n" + fails + " FALLAN");
		if (fails > 0) System.exit(1);
	}
}
