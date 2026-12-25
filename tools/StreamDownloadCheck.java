import xyz.w4ve.wavemotes.client.music.StreamingDownload;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * Que se pueda escuchar una cancion mientras se esta bajando.
 *
 * <p>Lo que se comprueba, con archivos de verdad y sin abrir el juego:
 * que el lector arranca antes de que termine la descarga, que espera en vez de
 * dar el final por bueno, que lo que no es audio no se guarda ni se entrega, y
 * que el marcador de "a medias" desaparece al acabar (y se queda si falla).
 */
public final class StreamDownloadCheck {

	private static int failures;

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("wavechat-stream");
		try {
			readsWhileWriting(dir);
			refusesWhatIsNotAudio(dir);
			cleansUpAfterAFailure(dir);
			shortTrackStillPlays(dir);
		} finally {
			delete(dir);
		}
		System.out.println(failures == 0 ? "OK" : failures + " fallo(s)");
		System.exit(failures == 0 ? 0 : 1);
	}

	/** Lo importante: leer alcanza a quien escribe y se queda esperando. */
	private static void readsWhileWriting(Path dir) throws Exception {
		byte[] audio = ogg(600_000);
		Path target = dir.resolve("slow.ogg");
		// 40 KB cada 25 ms: bajar entero pasa del medio segundo, asi que si el
		// lector termina antes de tiempo se nota.
		StreamingDownload live = StreamingDownload.start(
				() -> new DribbleStream(audio, 40_000, 25), target);
		long started = System.currentTimeMillis();
		live.awaitStart();
		long waited = System.currentTimeMillis() - started;
		check("empieza sin esperar a todo (" + waited + " ms)", waited < 400);
		check("el marcador esta mientras baja",
				Files.exists(StreamingDownload.markerOf(target)));

		byte[] got;
		try (InputStream in = live.open()) {
			got = in.readAllBytes();
		}
		check("se leyo la cancion entera, esperando cuando hizo falta",
				Arrays.equals(audio, got));
		check("termino", live.complete());
		check("el marcador se fue al acabar",
				!Files.exists(StreamingDownload.markerOf(target)));
		check("el archivo quedo en su sitio", Files.size(target) == audio.length);
	}

	/** Una pagina de error no es una cancion: ni se guarda ni se entrega. */
	private static void refusesWhatIsNotAudio(Path dir) throws Exception {
		Path target = dir.resolve("html.ogg");
		StreamingDownload live = StreamingDownload.start(
				() -> new ByteArrayInputStream("<html>404</html>".getBytes()), target);
		boolean complained = false;
		try {
			live.awaitStart();
		} catch (Exception expected) {
			complained = true;
		}
		check("avisa de que no es audio", complained);
		check("no deja nada en la cache", !Files.exists(target));
		check("ni el marcador", !Files.exists(StreamingDownload.markerOf(target)));
	}

	/** Si la descarga se corta a medias, no queda media cancion haciendose pasar por entera. */
	private static void cleansUpAfterAFailure(Path dir) throws Exception {
		byte[] audio = ogg(300_000);
		Path target = dir.resolve("cut.ogg");
		StreamingDownload live = StreamingDownload.start(
				() -> new BrokenStream(audio, 150_000), target);
		live.awaitStart();
		// Se lee hasta donde llegue: la excepcion sale por el hilo de descarga.
		try (InputStream in = live.open()) {
			in.readAllBytes();
		} catch (IOException ignored) {
			// Cortar a medias es justo lo que se esta provocando.
		}
		waitUntilDone(live);
		check("una descarga cortada se anota como fallo", live.failure() != null);
		check("y no deja media cancion en la cache", !Files.exists(target));
	}

	/** Una cancion mas corta que el arranque tambien tiene que sonar. */
	private static void shortTrackStillPlays(Path dir) throws Exception {
		byte[] audio = ogg(1_000);
		Path target = dir.resolve("tiny.ogg");
		StreamingDownload live = StreamingDownload.start(
				() -> new ByteArrayInputStream(audio), target);
		live.awaitStart();
		byte[] got;
		try (InputStream in = live.open()) {
			got = in.readAllBytes();
		}
		check("una cancion corta se entrega entera", Arrays.equals(audio, got));
	}

	private static void waitUntilDone(StreamingDownload live) throws Exception {
		for (int i = 0; i < 200 && live.failure() == null && !live.complete(); i++) {
			Thread.sleep(10);
		}
	}

	/** Bytes que empiezan por OggS, que es lo unico que se mira. */
	private static byte[] ogg(int size) {
		byte[] data = new byte[size];
		data[0] = 'O';
		data[1] = 'g';
		data[2] = 'g';
		data[3] = 'S';
		for (int i = 4; i < size; i++) {
			data[i] = (byte) (i * 31);
		}
		return data;
	}

	/** Va soltando el archivo a cachos, como una conexion de verdad. */
	private static final class DribbleStream extends InputStream {
		private final byte[] data;
		private final int chunk;
		private final long pauseMillis;
		private int position;

		DribbleStream(byte[] data, int chunk, long pauseMillis) {
			this.data = data;
			this.chunk = chunk;
			this.pauseMillis = pauseMillis;
		}

		@Override
		public int read() {
			return position < data.length ? data[position++] & 0xFF : -1;
		}

		@Override
		public int read(byte[] buffer, int offset, int length) throws IOException {
			if (position >= data.length) {
				return -1;
			}
			try {
				Thread.sleep(pauseMillis);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new IOException("interrumpido");
			}
			int size = Math.min(Math.min(chunk, length), data.length - position);
			System.arraycopy(data, position, buffer, offset, size);
			position += size;
			return size;
		}
	}

	/** Se corta a la mitad, como una conexion que se cae. */
	private static final class BrokenStream extends InputStream {
		private final byte[] data;
		private final int breakAt;
		private int position;

		BrokenStream(byte[] data, int breakAt) {
			this.data = data;
			this.breakAt = breakAt;
		}

		@Override
		public int read() throws IOException {
			byte[] one = new byte[1];
			int read = read(one, 0, 1);
			return read < 0 ? -1 : one[0] & 0xFF;
		}

		@Override
		public int read(byte[] buffer, int offset, int length) throws IOException {
			if (position >= breakAt) {
				throw new IOException("se corto la conexion");
			}
			int size = Math.min(Math.min(64 * 1024, length), breakAt - position);
			System.arraycopy(data, position, buffer, offset, size);
			position += size;
			return size;
		}
	}

	private static void check(String what, boolean ok) {
		System.out.println((ok ? "  ok   " : "  FALLA ") + what);
		if (!ok) {
			failures++;
		}
	}

	private static void delete(Path dir) throws IOException {
		try (var files = Files.list(dir)) {
			for (Path file : files.toList()) {
				Files.deleteIfExists(file);
			}
		}
		Files.deleteIfExists(dir);
	}
}
