package xyz.w4ve.wavemotes.client.media;

import xyz.w4ve.wavemotes.client.WaveChatScreen;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Fullscreen viewer: opens when you click an image in chat. Wheel to zoom,
 * drag to pan, right click or Escape to leave.
 */
public class MediaViewerScreen extends Screen implements WaveChatScreen {
	private final String id;
	private final Screen parent;

	private float zoom = 1.0F;
	private float panX;
	private float panY;
	private boolean dragging;

	public MediaViewerScreen(String id, Screen parent) {
		super(Component.literal(id));
		this.id = id;
		this.parent = parent;
	}

	/**
	 * Our own flat background. The vanilla one runs a blur over the whole screen
	 * (since 1.20.2) and that smeared the very image we are looking at, which is
	 * the exact opposite of what anyone wants from a viewer.
	 */
	@Override
	public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		graphics.fill(0, 0, this.width, this.height, 0xE6000000);
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		// Background and widgets first, the image goes on top and unfiltered.
		super.render(graphics, mouseX, mouseY, partialTick);
		MediaStore.pumpUploads();
		MediaStore.Entry entry = MediaStore.get(id);
		MediaAsset asset = entry.asset();
		if (asset == null) {
			Component msg = entry.state() == MediaStore.Entry.State.ERROR
					? Component.literal("x " + (entry.error() == null ? "could not load" : entry.error()))
					: Component.literal("...");
			graphics.drawCenteredString(this.font, msg, this.width / 2, this.height / 2 - 4, 0xFFAAAAAA);
			return;
		}

		// Shrinks whatever does not fit, but does NOT enlarge on its own: at natural
		// size the image looks exactly as it is. The wheel is there to zoom in.
		float fit = Math.min(
				(this.width - 40) / (float) asset.frameWidth(),
				(this.height - 40) / (float) asset.frameHeight());
		fit = Math.min(fit, 1.0F);
		float shown = fit * zoom;
		// Smoothing only when it is genuinely enlarged; that way you see no bricks.
		asset.setBlur(shown > 1.5F);
		int w = Math.max(1, Math.round(asset.frameWidth() * shown));
		int h = Math.max(1, Math.round(asset.frameHeight() * shown));
		int x = Math.round((this.width - w) / 2.0F + panX);
		int y = Math.round((this.height - h) / 2.0F + panY);
		ChatMediaRenderer.drawWhole(graphics, asset, x, y, w, h, 1.0F);

		String info = asset.frameWidth() + "x" + asset.frameHeight()
				+ (asset.animated() ? " GIF" : "") + "  " + Math.round(shown * 100) + "%";
		graphics.drawCenteredString(this.font, Component.literal(info), this.width / 2, this.height - 14, 0xFF999999);
	}

	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		if (button == 1) {
			this.onClose();
			return true;
		}
		if (button == 0) {
			dragging = true;
			return true;
		}
		return super.mouseClicked(mouseX, mouseY, button);
	}

	@Override
	public boolean mouseReleased(double mouseX, double mouseY, int button) {
		dragging = false;
		return super.mouseReleased(mouseX, mouseY, button);
	}

	@Override
	public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
		if (dragging) {
			panX += (float) dragX;
			panY += (float) dragY;
			return true;
		}
		return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		float old = zoom;
		zoom = (float) Math.max(0.25, Math.min(8.0, zoom * (scrollY > 0 ? 1.15 : 1 / 1.15)));
		if (zoom != old) {
			// Keeps the point under the cursor roughly still while zooming.
			float k = zoom / old;
			panX = (float) ((panX + this.width / 2.0 - mouseX) * k - this.width / 2.0 + mouseX);
			panY = (float) ((panY + this.height / 2.0 - mouseY) * k - this.height / 2.0 + mouseY);
		}
		return true;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void onClose() {
		this.minecraft.setScreen(parent);
	}
}
