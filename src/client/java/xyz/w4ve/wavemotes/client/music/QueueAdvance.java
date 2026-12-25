package xyz.w4ve.wavemotes.client.music;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** A failed preparation holds the queue instead of consuming the rest of an album. */
public final class QueueAdvance {
	private QueueAdvance() {}
	@FunctionalInterface public interface Resolve { Track apply(Track track) throws Exception; }
	@FunctionalInterface public interface Load<A> { A apply(Track track) throws Exception; }
	@FunctionalInterface public interface Start<A> { void accept(Track track, A audio) throws Exception; }

	public static <A> void run(Track requested, Resolve resolve, Load<A> load,
			Start<A> start, BooleanSupplier current, Consumer<Track> restore,
			Consumer<Exception> failed) {
		try {
			Track ready = resolve.apply(requested);
			if (!current.getAsBoolean()) return;
			A audio = load.apply(ready);
			if (current.getAsBoolean()) start.accept(ready, audio);
		} catch (Exception error) {
			if (current.getAsBoolean()) {
				restore.accept(requested);
				failed.accept(error);
			}
		}
	}
}
