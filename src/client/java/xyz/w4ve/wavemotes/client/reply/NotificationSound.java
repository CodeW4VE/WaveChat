package xyz.w4ve.wavemotes.client.reply;

import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.WaveMotesConfig;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.JOrbisAudioStream;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;

import java.nio.ByteBuffer;
import java.time.LocalDate;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;

/** Alert independent of the Minecraft mixer, for the always-audible mode. */
public final class NotificationSound {
	private NotificationSound() {}

	private static final ResourceLocation CREEPER =
			ResourceLocation.withDefaultNamespace("entity.creeper.primed");
	private static final ResourceLocation DEFAULT =
			ResourceLocation.parse(WaveMotesConfig.DEFAULT_NOTIFICATION_SOUND);
	private static final int RATE = 44_100;
	private static final double MAX_SECONDS = 2.5;
	private static final AtomicLong LAST = new AtomicLong();
	private static final ExecutorService AUDIO = Executors.newSingleThreadExecutor(r -> {
		Thread thread = new Thread(r, "WaveChat-Notification");
		thread.setDaemon(true);
		return thread;
	});

	/** Honours the independent output option and the April Fools easter egg. */
	public static void playConfigured() {
		play(isAprilFools(LocalDate.now()));
	}

	/** Allows testing both alerts without changing the system date. */
	public static void playTest(boolean creeper) {
		play(creeper);
	}

	private static void play(boolean creeper) {
		WaveMotesConfig cfg = WaveMotesConfig.get();
		Minecraft mc = Minecraft.getInstance();
		ResourceLocation eventId = resolveEvent(mc, creeper ? CREEPER : configuredId(cfg));
		float pitch = creeper ? 1.0F : pitchForSemitone(cfg.notificationSoundSemitone);
		float volume = Mth.clamp(cfg.notificationSoundVolume / 100.0F, 0.0F, 1.0F);
		if (volume <= 0.0F) {
			return;
		}
		if (cfg.notificationSoundAlwaysAudible) {
			playAlways(mc, eventId, pitch, volume, creeper);
			return;
		}
		mc.getSoundManager().play(new SimpleSoundInstance(
				eventId, SoundSource.MASTER, volume, pitch,
				SoundInstance.createUnseededRandom(), false, 0,
				SoundInstance.Attenuation.NONE, 0.0, 0.0, 0.0, true));
	}

	private static ResourceLocation configuredId(WaveMotesConfig cfg) {
		ResourceLocation parsed = ResourceLocation.tryParse(cfg.notificationSoundId);
		return parsed == null ? DEFAULT : parsed;
	}

	/** Exact musical conversion; kept public for the regression test. */
	public static float pitchForSemitone(int semitone) {
		int clamped = Mth.clamp(semitone, -12, 12);
		return (float) Math.pow(2.0, clamped / 12.0);
	}

	private static ResourceLocation resolveEvent(Minecraft mc, ResourceLocation requested) {
		return mc.getSoundManager().getSoundEvent(requested) == null ? DEFAULT : requested;
	}

	public static boolean isAprilFools(LocalDate date) {
		return date != null && date.getMonthValue() == 4 && date.getDayOfMonth() == 1;
	}

	private static void playAlways(Minecraft mc, ResourceLocation eventId, float chosenPitch,
			float chosenVolume, boolean creeper) {
		long now = System.currentTimeMillis();
		long previous = LAST.getAndSet(now);
		if (now - previous < 120) {
			return;
		}

		// Resolve the event and its specific variant on the client thread. The OGG
		// is decoded afterwards on our thread, so as not to freeze a frame.
		RandomSource random = RandomSource.create();
		WeighedSoundEvents event = mc.getSoundManager().getSoundEvent(eventId);
		Sound sound = event == null ? SoundManager.EMPTY_SOUND : event.getSound(random);
		Resource resource = sound == SoundManager.EMPTY_SOUND
				? null : mc.getResourceManager().getResource(sound.getPath()).orElse(null);
		if (resource == null) {
			AUDIO.execute(() -> playFallbackNow(creeper, chosenVolume));
			return;
		}
		float pitch = Mth.clamp(chosenPitch * sound.getPitch().sample(random), 0.25F, 4.0F);
		float volume = Mth.clamp(chosenVolume * sound.getVolume().sample(random), 0.0F, 1.0F);
		AUDIO.execute(() -> {
			try {
				playResourceNow(resource, pitch, volume);
			} catch (Exception e) {
				WaveMotes.LOGGER.debug("[WaveChat] could not take the alert out of the mixer: {}",
						e.toString());
				playFallbackNow(creeper, chosenVolume);
			}
		});
	}

	private static void playResourceNow(Resource resource, float pitch, float volume)
			throws Exception {
		try (JOrbisAudioStream stream = new JOrbisAudioStream(resource.open())) {
			AudioFormat format = stream.getFormat();
			int maxBytes = Math.max(format.getFrameSize(),
					(int) (format.getFrameRate() * format.getFrameSize() * MAX_SECONDS));
			ByteBuffer decoded = stream.read(maxBytes);
			byte[] source = new byte[decoded.remaining()];
			decoded.get(source);
			byte[] pcm = resample(source, format, pitch, volume);
			if (pcm.length == 0) {
				return;
			}
			try (SourceDataLine line = AudioSystem.getSourceDataLine(format)) {
				line.open(format, Math.min(pcm.length, maxBytes));
				line.start();
				line.write(pcm, 0, pcm.length);
				line.drain();
			}
		}
	}

	/** Resamples without changing the output format, so Java Sound accepts the pitch. */
	private static byte[] resample(byte[] source, AudioFormat format, float pitch, float volume) {
		int frameSize = format.getFrameSize();
		int channels = format.getChannels();
		if (source.length < frameSize || format.getSampleSizeInBits() != 16
				|| format.isBigEndian() || frameSize != channels * 2) {
			throw new IllegalArgumentException("formato PCM inesperado: " + format);
		}
		int sourceFrames = source.length / frameSize;
		int maxFrames = (int) (format.getFrameRate() * MAX_SECONDS);
		int outputFrames = Math.min(maxFrames,
				Math.max(1, (int) Math.ceil(sourceFrames / (double) pitch)));
		byte[] output = new byte[outputFrames * frameSize];
		for (int frame = 0; frame < outputFrames; frame++) {
			double position = frame * (double) pitch;
			int first = Math.min(sourceFrames - 1, (int) position);
			int second = Math.min(sourceFrames - 1, first + 1);
			double fraction = position - first;
			for (int channel = 0; channel < channels; channel++) {
				short a = sample(source, first * frameSize + channel * 2);
				short b = sample(source, second * frameSize + channel * 2);
				int value = (int) Math.round((a + (b - a) * fraction) * volume);
				value = Mth.clamp(value, Short.MIN_VALUE, Short.MAX_VALUE);
				int at = frame * frameSize + channel * 2;
				output[at] = (byte) value;
				output[at + 1] = (byte) (value >>> 8);
			}
		}
		return output;
	}

	private static short sample(byte[] pcm, int at) {
		return (short) ((pcm[at] & 0xFF) | (pcm[at + 1] << 8));
	}

	private static void playFallbackNow(boolean creeper, float volume) {
		AudioFormat format = new AudioFormat(RATE, 16, 1, true, false);
		int samples = RATE * (creeper ? 650 : 160) / 1000;
		byte[] pcm = new byte[samples * 2];
		double filteredNoise = 0.0;
		for (int i = 0; i < samples; i++) {
			double progress = (double) i / samples;
			double signal;
			if (creeper) {
				filteredNoise = filteredNoise * 0.72
						+ ThreadLocalRandom.current().nextDouble(-1.0, 1.0) * 0.28;
				double swell = Math.sin(progress * Math.PI / 2.0);
				signal = filteredNoise * swell * 10_000;
			} else {
				double envelope = Math.min(1.0, progress / 0.06)
						* Math.min(1.0, (1.0 - progress) / 0.28);
				double seconds = (double) i / RATE;
				double tone = Math.sin(2.0 * Math.PI * 880.0 * seconds)
						+ 0.35 * Math.sin(2.0 * Math.PI * 1320.0 * seconds);
				signal = tone * envelope * 4_800;
			}
			short value = (short) (signal * volume);
			pcm[i * 2] = (byte) value;
			pcm[i * 2 + 1] = (byte) (value >>> 8);
		}
		try (SourceDataLine line = AudioSystem.getSourceDataLine(format)) {
			line.open(format, pcm.length);
			line.start();
			line.write(pcm, 0, pcm.length);
			line.drain();
		} catch (Exception e) {
			WaveMotes.LOGGER.debug("[WaveChat] always-audible alert unavailable: {}",
					e.toString());
		}
	}
}
