package xyz.w4ve.wavemotes.client.music;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;

/**
 * How long an OGG lasts, without decoding it.
 *
 * <p>The progress bar needs the length before the first note, and decoding the
 * whole file to count samples would cost a second and the memory of the track.
 * Ogg already carries the answer: the last page holds the granule position, the
 * number of samples up to that point, and the first page's header has the rate.
 *
 * <p>Returns 0 when it cannot tell, and the HUD simply shows elapsed time with
 * no bar rather than a wrong one.
 */
public final class OggDuration {
	private OggDuration() {}

	/** Ogg pages are at most 64 KB, so the last one lives inside this tail. */
	private static final int TAIL = 96 * 1024;
	private static final byte[] MAGIC = {'O', 'g', 'g', 'S'};

	public static double of(Path file) {
		try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "r")) {
			int rate = sampleRate(raf);
			if (rate <= 0) {
				return 0.0;
			}
			long samples = lastGranule(raf);
			return samples <= 0 ? 0.0 : samples / (double) rate;
		} catch (Exception e) {
			return 0.0;
		}
	}

	/** Vorbis identification header: the rate sits 12 bytes into the packet. */
	private static int sampleRate(RandomAccessFile raf) throws IOException {
		byte[] head = new byte[512];
		raf.seek(0);
		int read = raf.read(head);
		for (int i = 0; i + 6 < read; i++) {
			// The identification packet starts with 0x01 "vorbis".
			if (head[i] == 1 && head[i + 1] == 'v' && head[i + 2] == 'o' && head[i + 3] == 'r'
					&& head[i + 4] == 'b' && head[i + 5] == 'i' && head[i + 6] == 's') {
				int at = i + 12;
				if (at + 4 > read) {
					return 0;
				}
				return ByteBuffer.wrap(head, at, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
			}
		}
		return 0;
	}

	private static long lastGranule(RandomAccessFile raf) throws IOException {
		long length = raf.length();
		int size = (int) Math.min(TAIL, length);
		byte[] tail = new byte[size];
		raf.seek(length - size);
		raf.readFully(tail);
		for (int i = size - 27; i >= 0; i--) {
			if (tail[i] == MAGIC[0] && tail[i + 1] == MAGIC[1]
					&& tail[i + 2] == MAGIC[2] && tail[i + 3] == MAGIC[3]) {
				return ByteBuffer.wrap(tail, i + 6, 8).order(ByteOrder.LITTLE_ENDIAN).getLong();
			}
		}
		return 0;
	}
}
