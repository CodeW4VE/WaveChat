package xyz.w4ve.wavemotes.client.music;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A download you can already listen to.
 *
 * <p>Waiting for the whole file was what separated this from a music bot: a
 * nine minute song is eight megabytes, and nobody wants to watch "getting it
 * ready" while they arrive. The bytes are written to the cached file and read
 * back from it at the same time, so the needle drops on the first kilobytes and
 * the rest lands underneath while it plays.
 *
 * <p><b>What is checked before a single byte is handed over</b>: the status
 * code (by whoever opens the source) and that the first four bytes are
 * {@code OggS}. Feeding a decoder an error page fails in a way nobody can read,
 * and caching one is how a song became unplayable forever once already.
 *
 * <p><b>The file is written under its final name, and a marker says it is not
 * finished yet.</b> The obvious way round (write to {@code .part}, rename at
 * the end) cannot work here: a rename while somebody has the file open is fine
 * on Linux and an error on Windows, which is where nearly everyone plays. So
 * the marker is what is deleted at the end, and a marker left behind by a game
 * that was closed mid-download means the audio next to it is incomplete and
 * gets thrown away.
 *
 * <p>The reading side blocks when it catches up with the writing side, which is
 * the whole trick, but it never blocks forever: a download that stops sending
 * ends the stream, and the song ends early instead of the game freezing.
 */
public final class StreamingDownload implements AutoCloseable {

	/** Enough of a head start that the decoder never starves on the first read. */
	private static final long HEAD_START_BYTES = 96 * 1024;
	/** How long the reader waits for bytes that never come before giving up. */
	private static final long STALL_MILLIS = 30_000;
	/** How often the reader looks again once it has caught up. */
	private static final long POLL_MILLIS = 20;

	private static final Object FILES=new Object();
    private static final java.util.Map<Path,StreamingDownload> ACTIVE=new java.util.HashMap<>();
    private final Path target;
    private final Path writing;
    private volatile Path finishedFile;
    private volatile InputStream networkInput;
	private final Path marker;
	private final Thread thread;
	private final CountDownLatch ready = new CountDownLatch(1);
	private final AtomicLong written = new AtomicLong();
	private final AtomicBoolean done = new AtomicBoolean();
	private final AtomicReference<Exception> failure = new AtomicReference<>();
	private volatile boolean cancelled;

	/** Opens the source. Separate so a harness can hand it anything. */
	public interface Source {
		InputStream open() throws Exception;
	}

	private StreamingDownload(Source source, Path target, Path marker) {
		this.target = target;
        this.writing=target.resolveSibling("."+target.getFileName()+"."+java.util.UUID.randomUUID()+".download");
		this.marker = marker;
		this.thread = new Thread(() -> pump(source), "WaveChat-Music-Download");
		this.thread.setDaemon(true);

	}

	/** The marker that says this file is still being written. */
	public static Path markerOf(Path target) {
		return target.resolveSibling(target.getFileName() + ".part");
	}

	/**
	 * Starts fetching in the background.
	 *
	 * @param target where the song belongs in the cache
	 */
    public static StreamingDownload start(Source source,Path target)throws IOException{
        target=target.toAbsolutePath().normalize();
        Path parent=target.getParent();if(parent!=null)Files.createDirectories(parent);
        synchronized(FILES){
            var live=new StreamingDownload(source,target,markerOf(target));
            Files.createFile(live.writing);
            Files.writeString(live.marker,"downloading");
            ACTIVE.put(target,live);
            live.thread.start();return live;
        }
    }

    private void pump(Source source){
        Exception problem=null;
        try(InputStream in=source.open();OutputStream out=Files.newOutputStream(writing)){
            networkInput=in;
            if(cancelled)throw new IOException("download cancelled");
            // TCP is allowed to split even the four-byte Ogg signature.
            byte[] header=in.readNBytes(4);
            if(header.length!=4||header[0]!='O'||header[1]!='g'||header[2]!='g'||header[3]!='S')throw new IOException("what came back is not audio");
            out.write(header);out.flush();written.set(4);
            byte[] buffer=new byte[64*1024];int read;
            while(!cancelled&&(read=in.read(buffer))>=0){
                if(read==0)continue;
                out.write(buffer,0,read);out.flush();
                if(written.addAndGet(read)>=HEAD_START_BYTES)ready.countDown();
            }
            if(cancelled)throw new IOException("download cancelled");
        }catch(Exception e){problem=e;}
        finally{
            networkInput=null;finish(problem);done.set(true);ready.countDown();
        }
    }
    private void finish(Exception problem){
        synchronized(FILES){
            boolean owner=ACTIVE.get(target)==this;
            try{
                if(problem!=null||cancelled)Files.deleteIfExists(writing);
                else if(owner){
                    try{Files.move(writing,target,java.nio.file.StandardCopyOption.REPLACE_EXISTING,java.nio.file.StandardCopyOption.ATOMIC_MOVE);}
                    catch(java.nio.file.AtomicMoveNotSupportedException e){Files.move(writing,target,java.nio.file.StandardCopyOption.REPLACE_EXISTING);}
                    finishedFile=target;
                }else finishedFile=writing;
                if(owner){Files.deleteIfExists(marker);ACTIVE.remove(target);}
            }catch(Exception e){if(problem==null)problem=e;}
            if(problem!=null)failure.compareAndSet(null,problem);
        }
    }

	/**
	 * Waits until there is something worth playing.
	 *
	 * @throws Exception whatever went wrong, if it did
	 */
	public void awaitStart() throws Exception {
		ready.await();
		Exception problem = failure.get();
		if (problem != null) {
			throw problem;
		}
	}

	/** True once the file is complete and sitting where it belongs. */
	public boolean complete() {
		return done.get() && failure.get() == null && !cancelled;
	}

	public Exception failure() {
		return failure.get();
	}

	public Path file() {
		return finishedFile==null?writing:finishedFile;
	}

	public long bytes() {
		return written.get();
	}

	/**
	 * A stream over what has arrived so far, that keeps up with the download.
	 *
	 * <p>Opened fresh every time, which is what moving the needle needs: the
	 * player reopens the source to seek, and by then the download may well be
	 * over.
	 */
	public InputStream open() throws IOException {
		if (complete()) {
			return Files.newInputStream(file());
		}
		return new TailStream();
	}

	@Override
	public void close() {
        if(complete())return;
        cancelled=true;failure.compareAndSet(null,new IOException("download cancelled"));
        InputStream in=networkInput;if(in!=null)try{in.close();}catch(IOException ignored){}
        thread.interrupt();ready.countDown();if(done.get())finish(failure.get());
	}

	/**
	 * Reads a file that is still being written, waiting at the end instead of
	 * calling it the end.
	 */
	private final class TailStream extends InputStream {
		private final InputStream inner = Files.newInputStream(writing);
		private long position;

		TailStream() throws IOException {}

		@Override
		public int read() throws IOException {
			byte[] one = new byte[1];
			int read = read(one, 0, 1);
			return read < 0 ? -1 : one[0] & 0xFF;
		}

		@Override
		public int read(byte[] buffer, int offset, int length) throws IOException {
			// Asking for nothing is answered with nothing, and this is not the
			// pedantry it looks like: readAllBytes asks for zero bytes every time
			// it fills its buffer, and waiting for bytes that were never asked
			// for is a stream that hangs until the stall timeout fires.
			if (length == 0) {
				return 0;
			}
			long waitedSince = 0;
			while (true) {
				long available = written.get() - position;
				if (available > 0) {
					int read = inner.read(buffer, offset, (int) Math.min(length, available));
					if (read > 0) {
						position += read;
						return read;
					}
				}
				if (done.get() && written.get() - position <= 0) {
					// Nothing more is coming: the end of the song, or whatever
					// stopped it. Either way this stream is over.
                    Exception error=failure.get();if(error!=null)throw new IOException("audio download failed",error);
                    return -1;
				}
				long now = System.currentTimeMillis();
				if (waitedSince == 0) {
					waitedSince = now;
				} else if (now - waitedSince > STALL_MILLIS) {
					throw new IOException("the download stopped sending");
				}
				try {
					TimeUnit.MILLISECONDS.sleep(POLL_MILLIS);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					return -1;
				}
			}
		}

		@Override
		public int available() {
			return (int) Math.max(0, Math.min(Integer.MAX_VALUE, written.get() - position));
		}

		@Override
		public void close() throws IOException {
			inner.close();
			// Windows may keep a failed cache file locked until its reader closes.
			if (done.get() && (failure.get() != null || cancelled)) finish(failure.get());
		}
	}
}
