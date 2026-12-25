package xyz.w4ve.wavemotes.client.chat;

import net.minecraft.client.gui.components.EditBox;

/** Transfers an unsuccessful draft back into the ordinary Minecraft chat screen. */
public interface NativeChatHost {
    EditBox wavechat$nativeInput();
    NativeChatInput wavechat$nativeActions();
    void wavechat$nativeActions(NativeChatInput actions);
    String wavechat$normalizeNative(String message);
    boolean wavechat$legacyPopupOpen();
}
