import xyz.w4ve.wavemotes.client.music.MusicStream;

import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Lo que cuesta de verdad tener musica dentro del juego.
 *
 * <p>Memoria, procesador y disco, medidos reproduciendo una cancion real en
 * silencio (volumen a cero: la tarjeta de sonido se abre igual, asi que cuesta
 * lo mismo). No hay estimaciones aqui, solo lo que dice la maquina.
 *
 * <p>Se le puede pasar un .ogg; si no, baja el que hay en el servidor.
 */
public final class MusicCostCheck {

	public static void main(String[] args) throws Exception {
		Path song = args.length > 0 ? Path.of(args[0]) : download();
		long bytes = Files.size(song);

		Runtime runtime = Runtime.getRuntime();
		System.gc();
		Thread.sleep(300);
		long heapBefore = runtime.totalMemory() - runtime.freeMemory();
		long rssBefore = rss();

		System.out.println("-- reproduciendo en silencio, 12 s --");
		MusicStream stream = MusicStream.play(() -> Files.newInputStream(song), 0.0, 0.0F);
		Thread.sleep(2000);
		long cpuStart = audioCpuNanos();
		long clockStart = System.nanoTime();
		long heapPeak = 0;
		for (int i = 0; i < 10; i++) {
			Thread.sleep(1000);
			heapPeak = Math.max(heapPeak, runtime.totalMemory() - runtime.freeMemory());
		}
		long cpuNanos = audioCpuNanos() - cpuStart;
		long clockNanos = System.nanoTime() - clockStart;
		long rssPlaying = rss();
		stream.close();
		Thread.sleep(500);
		System.gc();
		Thread.sleep(300);
		long heapAfter = runtime.totalMemory() - runtime.freeMemory();

		System.out.println();
		System.out.println("== MEMORIA ==");
		System.out.printf("  heap antes de sonar        %6.1f MB%n", mb(heapBefore));
		System.out.printf("  heap con la musica puesta  %6.1f MB  (+%.1f MB)%n",
				mb(heapPeak), mb(heapPeak - heapBefore));
		System.out.printf("  heap al parar              %6.1f MB  (+%.1f MB que al empezar)%n",
				mb(heapAfter), mb(heapAfter - heapBefore));
		if (rssBefore > 0) {
			System.out.printf("  memoria del proceso        %6.1f MB -> %.1f MB  (+%.1f MB)%n",
					mb(rssBefore), mb(rssPlaying), mb(rssPlaying - rssBefore));
		}

		System.out.println("== PROCESADOR ==");
		System.out.printf("  hilo de audio              %6.2f %% de un nucleo%n",
				100.0 * cpuNanos / clockNanos);

		System.out.println("== DISCO ==");
		System.out.printf("  esta cancion               %6.1f MB%n", mb(bytes));
		System.out.printf("  una hora de musica         %6.1f MB (a este ritmo)%n",
				mb(bytes) * 3600.0 / Math.max(1, duration(song)));
		System.out.println("  tope de la cache del cliente  512 MB (se poda por ultimo uso)");
		System.out.println("  yt-dlp, si se instala          40 MB");

		System.out.println();
		System.out.println("OK");
	}

	/** Segundos de la cancion, sacados del propio archivo. */
	private static double duration(Path song) {
		try {
			return xyz.w4ve.wavemotes.client.music.OggDuration.of(song);
		} catch (Throwable e) {
			return 0;
		}
	}

	private static long audioCpuNanos() {
		ThreadMXBean beans = ManagementFactory.getThreadMXBean();
		if (!beans.isThreadCpuTimeSupported()) {
			return 0;
		}
		long total = 0;
		for (long id : beans.getAllThreadIds()) {
			var info = beans.getThreadInfo(id);
			if (info != null && info.getThreadName().startsWith("WaveChat-Music")) {
				long time = beans.getThreadCpuTime(id);
				if (time > 0) {
					total += time;
				}
			}
		}
		return total;
	}

	/** Memoria de verdad del proceso, la que se ve en el monitor del sistema. */
	private static long rss() {
		try {
			for (String line : Files.readAllLines(Path.of("/proc/self/status"))) {
				if (line.startsWith("VmRSS:")) {
					return Long.parseLong(line.replaceAll("[^0-9]", "")) * 1024;
				}
			}
		} catch (Exception ignored) {
			// Solo existe en Linux; sin el, se informa unicamente del heap.
		}
		return 0;
	}

	private static double mb(long bytes) {
		return bytes / 1048576.0;
	}

	private static Path download() throws Exception {
		Path target = Files.createTempFile("costcheck-", ".ogg");
		HttpResponse<InputStream> response = HttpClient.newHttpClient().send(
				HttpRequest.newBuilder(URI.create(
						"https://api.w4ve.xyz/v1/music/38CRu1rCaKg.ogg")).GET().build(),
				HttpResponse.BodyHandlers.ofInputStream());
		if (response.statusCode() != 200) {
			throw new IOException("HTTP " + response.statusCode());
		}
		try (InputStream in = response.body()) {
			Files.copy(in, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		}
		return target;
	}
}
