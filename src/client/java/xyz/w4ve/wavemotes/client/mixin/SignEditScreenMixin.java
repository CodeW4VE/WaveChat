package xyz.w4ve.wavemotes.client.mixin;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.font.TextFieldHelper;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.network.chat.Component;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import xyz.w4ve.wavemotes.client.EmoteCatalog;
import xyz.w4ve.wavemotes.client.WaveChatScope;
import xyz.w4ve.wavemotes.client.WaveMotesConfig;
import xyz.w4ve.wavemotes.client.reply.EmotePicker;

/**
 * Emotes on signs: a button next to Done opens the emote picker and the click
 * puts the glyph where the cursor is.
 *
 * <p>Until 5.0.0 this turned {@code :name:} into the glyph on Done. People got
 * emotes they never asked for, and a picker is how everybody expects emoji to
 * work anyway, so the sign is now left exactly as it was typed and the only way
 * to get an emote on it is to pick one.
 *
 * <p>What goes into the sign is the glyph itself, so <b>everybody sees it</b>,
 * mod or no mod: the server resource pack draws it. That is also why the picker
 * only offers MineWave emotes here, see {@link EmotePicker#EmotePicker(int, int, boolean)}.
 */
@Mixin(AbstractSignEditScreen.class)
public abstract class SignEditScreenMixin extends Screen {
	protected SignEditScreenMixin(Component title) {
		super(title);
	}

	@Shadow private TextFieldHelper signField;

	@Unique private static final int BUTTON = 20;
	/** The emote drawn on the button; any MineWave emote will do if it is gone. */
	@Unique private static final String[] ICONS = {"tet", "happ", "monke"};

	@Unique private EmotePicker wavemotes$picker;
	@Unique private int wavemotes$buttonX;
	@Unique private int wavemotes$buttonY;

	@Inject(method = "init", at = @At("TAIL"))
	private void wavemotes$addEmoteButton(CallbackInfo ci) {
		wavemotes$picker = null;
		if (!WaveMotesConfig.get().signEmotesEnabled || !WaveChatScope.active()
				|| EmoteCatalog.builtinNames().isEmpty()) {
			return;
		}
		// Vanilla's Done is 200 wide, centred, at height/4 + 144. A square button
		// right after it still fits on the narrowest GUI (320 scaled pixels).
		wavemotes$buttonX = this.width / 2 + 104;
		wavemotes$buttonY = this.height / 4 + 144;
		addRenderableWidget(Button.builder(Component.literal(wavemotes$icon()), b -> wavemotes$toggle())
				.bounds(wavemotes$buttonX, wavemotes$buttonY, BUTTON, BUTTON)
				.tooltip(Tooltip.create(Component.translatable("wavechat.sign.emotes")))
				.build());
	}

	@Unique
	private static String wavemotes$icon() {
		for (String name : ICONS) {
			String glyph = EmoteCatalog.builtinInsert(name);
			if (glyph != null) {
				return glyph;
			}
		}
		String first = EmoteCatalog.builtinInsert(EmoteCatalog.builtinNames().get(0));
		return first != null ? first : ":)";
	}

	@Unique
	private void wavemotes$toggle() {
		if (wavemotes$picker != null) {
			wavemotes$picker = null;
			return;
		}
		// Above the button, right edges lined up, and always inside the screen.
		int x = Math.max(2, Math.min(this.width - EmotePicker.WIDTH - 2,
				wavemotes$buttonX + BUTTON - EmotePicker.WIDTH));
		int y = Math.max(2, wavemotes$buttonY - 2 - EmotePicker.HEIGHT);
		EmotePicker picker = new EmotePicker(x, y, true);
		wavemotes$picker = picker.isEmpty() ? null : picker;
	}

	/** The preview while typing, in the same colours as the placed sign (see SignEmotes). */
	@org.spongepowered.asm.mixin.injection.Redirect(method = "renderSignText", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/GuiGraphics;drawString(Lnet/minecraft/client/gui/Font;Ljava/lang/String;IIIZ)I"))
	private int wavemotes$previewInColour(GuiGraphics graphics, net.minecraft.client.gui.Font font,
			String text, int x, int y, int color, boolean shadow) {
		if (!xyz.w4ve.wavemotes.client.SignEmotes.active()) {
			return graphics.drawString(font, text, x, y, color, shadow);
		}
		return graphics.drawString(font, xyz.w4ve.wavemotes.client.SignEmotes.colour(text), x, y, color, shadow);
	}

	@Inject(method = "render", at = @At("TAIL"))
	private void wavemotes$renderPicker(GuiGraphics graphics, int mouseX, int mouseY, float partialTick,
			CallbackInfo ci) {
		if (wavemotes$picker != null) {
			wavemotes$picker.render(graphics, this.font, mouseX, mouseY);
		}
	}

	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		if (wavemotes$picker != null) {
			if (wavemotes$picker.inside(mouseX, mouseY)) {
				String glyph = wavemotes$picker.clicked(mouseX, mouseY);
				if (glyph != null && signField != null) {
					// The helper checks the line still fits on the sign: if it does
					// not, nothing is inserted rather than the server trimming it.
					signField.insertText(glyph);
				}
				return true;
			}
			boolean onButton = mouseX >= wavemotes$buttonX && mouseX < wavemotes$buttonX + BUTTON
					&& mouseY >= wavemotes$buttonY && mouseY < wavemotes$buttonY + BUTTON;
			if (!onButton) {
				// A click anywhere else closes it, the way a dropdown does.
				wavemotes$picker = null;
			}
		}
		return super.mouseClicked(mouseX, mouseY, button);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (wavemotes$picker != null && wavemotes$picker.inside(mouseX, mouseY)) {
			wavemotes$picker.scroll(scrollY);
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	/** While the picker is open the keyboard filters it instead of writing on the sign. */
	@Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
	private void wavemotes$pickerKeys(int keyCode, int scanCode, int modifiers,
			CallbackInfoReturnable<Boolean> cir) {
		if (wavemotes$picker == null) {
			return;
		}
		if (keyCode == 256) { // Escape closes the picker, not the sign
			wavemotes$picker = null;
		} else if (keyCode == 259) { // Backspace
			wavemotes$picker.backspace();
		}
		cir.setReturnValue(true);
	}

	@Inject(method = "charTyped", at = @At("HEAD"), cancellable = true)
	private void wavemotes$pickerChars(char character, int modifiers, CallbackInfoReturnable<Boolean> cir) {
		if (wavemotes$picker == null) {
			return;
		}
		if (character == '_' || Character.isLetterOrDigit(character)) {
			wavemotes$picker.type(character);
		}
		cir.setReturnValue(true);
	}
}
