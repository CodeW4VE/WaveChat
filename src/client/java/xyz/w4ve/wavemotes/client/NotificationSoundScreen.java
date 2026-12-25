package xyz.w4ve.wavemotes.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import xyz.w4ve.wavemotes.client.reply.NotificationSound;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Selector buscable de cualquier evento de sonido cargado por Minecraft. */
public final class NotificationSoundScreen extends Screen {
	private static final int ROW_H = 21;

	private final Screen parent;
	private final WaveMotesConfig cfg = WaveMotesConfig.get();
	private final List<ResourceLocation> allSounds = new ArrayList<>();
	private final List<ResourceLocation> filtered = new ArrayList<>();
	private final List<Button> soundButtons = new ArrayList<>();

	private EditBox search;
	private PitchSlider pitchSlider;
	private VolumeSlider volumeSlider;
	private int listX;
	private int listY;
	private int listWidth;
	private int visibleRows;
	private int scroll;

	public NotificationSoundScreen(Screen parent) {
		super(Component.translatable("screen.wavechat.notification_sound"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		int width = Math.min(400, this.width - 24);
		this.listX = (this.width - width) / 2;
		this.listWidth = width;
		this.listY = 58;
		int controlsTop = this.height - 76;
		this.visibleRows = Math.max(2, (controlsTop - 4 - listY) / ROW_H);

		allSounds.clear();
		allSounds.addAll(this.minecraft.getSoundManager().getAvailableSounds());
		allSounds.sort(Comparator.comparingInt(NotificationSoundScreen::soundPriority)
				.thenComparing(ResourceLocation::toString));

		search = new EditBox(this.font, listX, 33, width - 25, 20,
				Component.translatable("wavechat.sound.search"));
		search.setHint(Component.translatable("wavechat.sound.search"));
		search.setMaxLength(120);
		addRenderableWidget(search);
		addRenderableWidget(Button.builder(Component.literal("×"), b -> {
			search.setValue("");
			setInitialFocus(search);
		}).bounds(listX + width - 21, 33, 21, 20).build());
		search.setResponder(ignored -> {
			scroll = 0;
			filterAndRebuild();
		});

		int half = (width - 4) / 2;
		pitchSlider = addRenderableWidget(new PitchSlider(listX, controlsTop,
				half, 20, cfg.notificationSoundSemitone));
		volumeSlider = addRenderableWidget(new VolumeSlider(listX + half + 4, controlsTop,
				half, 20, cfg.notificationSoundVolume));

		int buttonsY = controlsTop + 24;
		addRenderableWidget(Button.builder(Component.translatable("wavechat.sound.preview"),
				b -> NotificationSound.playTest(false))
				.bounds(listX, buttonsY, half, 20).build());
		addRenderableWidget(Button.builder(Component.translatable("wavechat.sound.reset"), b -> {
			cfg.notificationSoundId = WaveMotesConfig.DEFAULT_NOTIFICATION_SOUND;
			cfg.notificationSoundSemitone = WaveMotesConfig.DEFAULT_NOTIFICATION_SEMITONE;
			cfg.notificationSoundVolume = WaveMotesConfig.DEFAULT_NOTIFICATION_VOLUME;
			pitchSlider.setSemitone(cfg.notificationSoundSemitone);
			volumeSlider.setPercent(cfg.notificationSoundVolume);
			search.setValue("");
			scrollToSelected();
			rebuildSoundButtons();
			NotificationSound.playTest(false);
		}).bounds(listX + half + 4, buttonsY, half, 20).build());

		addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
				.bounds(listX, this.height - 28, width, 20).build());

		filterAndRebuild();
		scrollToSelected();
		rebuildSoundButtons();
	}

	private static int soundPriority(ResourceLocation id) {
		String path = id.getPath();
		if (path.startsWith("block.note_block.")) {
			return 0;
		}
		if (path.startsWith("block.")) {
			return 1;
		}
		return 2;
	}

	private void filterAndRebuild() {
		if (search == null) {
			return;
		}
		String query = search.getValue().strip().toLowerCase(Locale.ROOT);
		filtered.clear();
		for (ResourceLocation id : allSounds) {
			if (query.isEmpty() || id.toString().toLowerCase(Locale.ROOT).contains(query)) {
				filtered.add(id);
			}
		}
		clampScroll();
		rebuildSoundButtons();
	}

	private void rebuildSoundButtons() {
		for (Button button : soundButtons) {
			removeWidget(button);
		}
		soundButtons.clear();
		clampScroll();
		for (int row = 0; row < visibleRows; row++) {
			int index = scroll + row;
			if (index >= filtered.size()) {
				break;
			}
			ResourceLocation id = filtered.get(index);
			boolean selected = id.toString().equals(cfg.notificationSoundId);
			Button button = Button.builder(Component.literal(
					(selected ? "▶ " : "") + id), b -> {
				cfg.notificationSoundId = id.toString();
				rebuildSoundButtons();
				NotificationSound.playTest(false);
			}).bounds(listX, listY + row * ROW_H, listWidth - 7, 20).build();
			soundButtons.add(addRenderableWidget(button));
		}
	}

	private void scrollToSelected() {
		for (int i = 0; i < filtered.size(); i++) {
			if (filtered.get(i).toString().equals(cfg.notificationSoundId)) {
				scroll = Math.max(0, i - visibleRows / 2);
				clampScroll();
				return;
			}
		}
	}

	private void clampScroll() {
		scroll = Math.max(0, Math.min(scroll, Math.max(0, filtered.size() - visibleRows)));
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (mouseX >= listX && mouseX < listX + listWidth
				&& mouseY >= listY && mouseY < listY + visibleRows * ROW_H) {
			int before = scroll;
			scroll -= (int) Math.signum(scrollY);
			clampScroll();
			if (scroll != before) {
				rebuildSoundButtons();
			}
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		super.render(graphics, mouseX, mouseY, partialTick);
		graphics.drawCenteredString(this.font, this.title, this.width / 2, 10, 0xFFFFFFFF);
		Component selected = Component.translatable("wavechat.sound.selected",
				cfg.notificationSoundId, filtered.size());
		graphics.drawCenteredString(this.font, selected, this.width / 2, 22, 0xFFAAAAAA);
		if (filtered.isEmpty()) {
			graphics.drawCenteredString(this.font, Component.translatable("wavechat.sound.none"),
					this.width / 2, listY + 8, 0xFF999999);
		}
		renderScrollBar(graphics);
	}

	private void renderScrollBar(GuiGraphics graphics) {
		if (filtered.size() <= visibleRows) {
			return;
		}
		int x = listX + listWidth - 5;
		int height = visibleRows * ROW_H - 1;
		graphics.fill(x, listY, x + 3, listY + height, 0x50303030);
		int thumb = Math.max(8, height * visibleRows / filtered.size());
		int travel = height - thumb;
		int max = filtered.size() - visibleRows;
		int y = listY + (max == 0 ? 0 : travel * scroll / max);
		graphics.fill(x, y, x + 3, y + thumb, 0xFFA0A0A0);
	}

	@Override
	public void onClose() {
		cfg.save();
		this.minecraft.setScreen(parent);
	}

	private final class PitchSlider extends AbstractSliderButton {
		PitchSlider(int x, int y, int width, int height, int semitone) {
			super(x, y, width, height, Component.empty(), (semitone + 12) / 24.0);
			updateMessage();
		}

		void setSemitone(int semitone) {
			this.value = (Math.max(-12, Math.min(12, semitone)) + 12) / 24.0;
			updateMessage();
		}

		@Override
		protected void updateMessage() {
			int semitone = (int) Math.round(this.value * 24.0) - 12;
			String shown = semitone > 0 ? "+" + semitone : String.valueOf(semitone);
			setMessage(Component.translatable("wavechat.sound.pitch", shown));
		}

		@Override
		protected void applyValue() {
			cfg.notificationSoundSemitone = (int) Math.round(this.value * 24.0) - 12;
		}
	}

	private final class VolumeSlider extends AbstractSliderButton {
		VolumeSlider(int x, int y, int width, int height, int percent) {
			super(x, y, width, height, Component.empty(), percent / 100.0);
			updateMessage();
		}

		void setPercent(int percent) {
			this.value = Math.max(0, Math.min(100, percent)) / 100.0;
			updateMessage();
		}

		@Override
		protected void updateMessage() {
			setMessage(Component.translatable("wavechat.sound.volume",
					(int) Math.round(this.value * 100.0)));
		}

		@Override
		protected void applyValue() {
			cfg.notificationSoundVolume = (int) Math.round(this.value * 100.0);
		}
	}
}
