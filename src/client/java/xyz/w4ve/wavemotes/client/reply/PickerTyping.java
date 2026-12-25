package xyz.w4ve.wavemotes.client.reply;

/**
 * A screen whose emote picker wants the typed characters before its text box.
 *
 * <p>ChatScreen does not declare charTyped (it is a default of
 * ContainerEventHandler), so there is nowhere on the screen to catch a letter:
 * it goes straight to the chat box. Until 5.0.4 the picker read letters from the
 * key code instead, which meant QWERTY letters on any layout, and the same letter
 * still landed in the chat box behind it. The box asks the screen first now.
 */
public interface PickerTyping {
	/** True if the picker is open and took the character (nothing else gets it). */
	boolean wavechat$pickerChar(char character);
}
