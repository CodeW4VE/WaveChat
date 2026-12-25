package xyz.w4ve.wavemotes.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer;

/**
 * How the chat looks: compact background, spacing between people, the time in the
 * corner, faces and the slide-in. Its own screen because the chat tab is already full,
 * and because these five are one decision ("how do I like my chat") more than five.
 */
public class ChatLookScreen extends Screen {
	private final Screen parent;
	private final WaveMotesConfig cfg = WaveMotesConfig.get();

	public ChatLookScreen(Screen parent) {
		super(Component.translatable("option.wavechat.chat_look.title"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		int w = Math.max(200, Math.min(320, this.width - 40));
		int x = this.width / 2 - w / 2;
		int y = 40;
		y = toggle(x, y, w, "compact", cfg.chatCompact, v -> cfg.chatCompact = v);
		y = toggle(x, y, w, "spacing", cfg.chatGroupSpacing, v -> cfg.chatGroupSpacing = v);
		y = toggle(x, y, w, "spacing_all", cfg.chatSpaceAll, v -> cfg.chatSpaceAll = v);
		y = toggle(x, y, w, "timestamps", cfg.chatTimestamps, v -> cfg.chatTimestamps = v);
		y = toggle(x, y, w, "faces", cfg.chatFaces, v -> cfg.chatFaces = v);
		y = toggle(x, y, w, "slide", cfg.chatSlideIn, v -> cfg.chatSlideIn = v);
		addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
				.bounds(x, this.height - 28, w, 20).build());
	}

	private int toggle(int x, int y, int w, String key, boolean value, java.util.function.Consumer<Boolean> set) {
		addRenderableWidget(CycleButton.onOffBuilder(value)
				.create(x, y, w, 20, Component.translatable("option.wavechat.chat_look." + key),
						(btn, val) -> {
							set.accept(val);
							cfg.save();
							// Rows are rebuilt with the new spacing, faces and wrapping.
							MinecraftChatRenderer.invalidate();
						}));
		return y + 24;
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
		super.render(g, mouseX, mouseY, delta);
		g.drawCenteredString(this.font, this.title, this.width / 2, 18, 0xFFFFFFFF);
	}

	@Override
	public void onClose() {
		cfg.save();
		this.minecraft.setScreen(parent);
	}
}
